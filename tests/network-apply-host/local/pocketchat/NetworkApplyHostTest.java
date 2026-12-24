package local.pocketchat;
import org.json.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
public final class NetworkApplyHostTest {
  static final JSONArray checks=new JSONArray();
  static void check(String name,boolean pass){checks.put(J.obj("name",name,"pass",pass));if(!pass)throw new AssertionError(name);}
  static void providerObservation(){
    NetworkUiProvider provider=new NetworkUiProvider();
    ChromiumRouteLease.Registry registry=new ChromiumRouteLease.Registry();
    Runnable observe=()->provider.observeChromiumLease(registry.snapshot());
    registry.addListener(observe);
    provider.retry.defer("saved-before-observer","waiting",100);
    long initial=provider.retry.nextAttempt;
    observe.run();
    check("Initial observer callback records only the baseline",provider.retry.observed&&provider.retry.nextAttempt==initial&&provider.main.queued.isEmpty());
    registry.addListener(observe);
    for(int i=0;i<100;i++)observe.run();
    check("Duplicate observations cannot wake an idle retry",provider.retry.nextAttempt==initial&&provider.main.queued.isEmpty());
    ChromiumRouteLease.Handle surface=registry.acquireSurface();
    ChromiumRouteLease.Handle download=registry.acquireDownload();
    ChromiumRouteLease.Snapshot stale=registry.snapshot();
    check("Busy surface and download preserve the deferred deadline",provider.chromiumUnavailable&&provider.retry.nextAttempt==initial&&provider.main.queued.isEmpty());
    surface.close();
    check("A retained download still prevents release",provider.chromiumUnavailable&&provider.main.queued.isEmpty());
    download.close();
    check("Final lease release wakes pending work once",provider.retry.nextAttempt==0&&provider.main.queued.size()==1);
    provider.main.queued.remove(0).run();
    check("Main handler drains the pending operation",provider.drains==1);
    provider.retry.defer("saved-before-observer","waiting",200);
    long second=provider.retry.nextAttempt;
    provider.observeChromiumLease(stale);
    check("A stale busy callback cannot retire the new retry",!provider.chromiumUnavailable&&provider.retry.nextAttempt==second);
    ChromiumRouteLease.Handle change=registry.tryChange();
    check("An active change also blocks a retry",provider.chromiumUnavailable&&provider.retry.nextAttempt==second);
    change.close();
    change.close();
    check("Repeated release does not duplicate the wake",provider.retry.nextAttempt==0&&provider.main.queued.size()==1);
    provider.main.queued.clear();
    provider.maintenanceStopped=true;
    registry.acquireSurface().close();
    check("Stopped provider ignores later callbacks",provider.main.queued.isEmpty());
    registry.removeListener(observe);
    provider.maintenanceStopped=false;
    registry.acquireDownload().close();
    check("Detached observer receives no release",provider.main.queued.isEmpty());
  }
  static final class PausedMap extends ConcurrentHashMap<String,JSONObject> {
    final CountDownLatch observed=new CountDownLatch(1),resume=new CountDownLatch(1);volatile boolean barrier;String boundary="";
    void pause(String phase){if(!barrier)return;boundary=phase;observed.countDown();try{if(!resume.await(5,TimeUnit.SECONDS))throw new AssertionError("Retirement barrier timed out");}catch(InterruptedException error){throw new AssertionError(error);}}
    @Override public boolean containsKey(Object key){boolean found=super.containsKey(key);if("expired".equals(key))pause("after-containsKey");return found;}
    @Override public JSONObject computeIfPresent(String key,BiFunction<? super String,? super JSONObject,? extends JSONObject> operation){if("expired".equals(key))pause("before-atomic-update");return super.computeIfPresent(key,operation);}
  }
  static void concurrentRetirement()throws Exception{
    PausedMap rows=new PausedMap();NetworkUiProvider provider=new NetworkUiProvider(rows);android.os.SystemClock.now=400000;
    rows.put("expired",J.obj("done",true,"ok",true,"message","original","finishedAt",0));for(int i=0;i<127;i++)rows.put("retained-"+i,J.obj("done",true,"finishedAt",400000));rows.barrier=true;
    AtomicReference<Throwable> failed=new AtomicReference<>();Thread callback=new Thread(()->{try{provider.recordResult("expired",false,"late result");}catch(Throwable error){failed.set(error);}},"late-result-main-adapter");callback.start();
    try{if(!rows.observed.await(5,TimeUnit.SECONDS))throw new AssertionError("Production completion did not reach its map boundary");synchronized(rows){provider.pruneJobs();check("Concurrent prune retires only the expired external result",rows.size()==127&&rows.get("expired")==null);rows.put("new-admission",J.obj("done",false));}}finally{rows.resume.countDown();}
    callback.join(5000);if(callback.isAlive())throw new AssertionError("Late completion did not return");if(failed.get()!=null)throw new AssertionError(failed.get());
    check("Production late completion cannot resurrect a concurrently retired result",rows.get("expired")==null&&rows.size()==NetworkUiProvider.MAX_JOBS&&rows.containsKey("new-admission"));
    boolean retained=true;for(int i=0;i<127;i++)retained&=rows.get("retained-"+i).optBoolean("done")&&rows.get("retained-"+i).optLong("finishedAt")==400000;check("Concurrent late callback preserves retained results and new active work",retained&&!rows.get("new-admission").optBoolean("done"));
  }
  public static void main(String[] args)throws Exception{
    NetworkApplyRetry retry=new NetworkApplyRetry();long at=100;
    long[] delays={2000,4000,8000,16000,30000,30000};
    for(long delay:delays){retry.defer("saved-a","等待网页恢复",at);check("Retry holds before "+at+" deadline",!retry.due("saved-a",at+delay-1));check("Retry becomes due at "+at+" deadline",retry.due("saved-a",at+delay));at+=delay;}
    retry.defer("saved-a","等待网页恢复",at);check("Unavailable event does not admit a retry",!retry.observe("document-unavailable",false)&&!retry.due("saved-a",at));
    check("Real availability transition wakes pending work",retry.observe("document-ready",true)&&retry.due("saved-a",at));
    retry.defer("saved-a","等待网页恢复",at);long next=retry.nextAttempt;
    for(int i=0;i<100;i++)if(retry.observe("document-ready",true))throw new AssertionError("Repeated status reset retry");
    check("Repeated unchanged observations retain backoff",retry.nextAttempt==next&&!retry.due("saved-a",at));
    retry.observePage("same-document",true,true,false);retry.defer("saved-a","等待完整草稿",at);long composerDeadline=retry.nextAttempt;
    check("Missing composer keeps pending backoff",!retry.observePage("same-document",true,true,false)&&retry.nextAttempt==composerDeadline);
    check("Composer recovery wakes the same unchanged document",retry.observePage("same-document",true,true,true)&&retry.nextAttempt==0);
    retry.defer("saved-a","等待完整草稿",at);long draftDeadline=retry.nextAttempt;
    for(int i=0;i<100;i++)if(retry.observePage("same-document",true,true,true))throw new AssertionError("Text editing must not wake the retry");
    check("Draft text changes are not event data and preserve backoff",retry.nextAttempt==draftDeadline);
    check("Incomplete draft fallback remains bounded at thirty seconds",draftDeadline-at==30000);
    check("New candidate starts without old candidate backoff",retry.due("saved-b",at)&&retry.failures==0&&retry.reason.isEmpty());
    retry.defer("saved-b","等待回复和文件操作结束",at);retry.clear();check("Cancellation removes pending retry identity",retry.key.isEmpty()&&retry.reason.isEmpty()&&retry.nextAttempt==0);
    NetworkUiProvider provider=new NetworkUiProvider();android.os.SystemClock.now=1000;
    for(int i=0;i<40;i++){String id="external-"+i;provider.jobs.put(id,J.obj("done",false));provider.recordResult(id,true,"complete");}
    for(int i=0;i<1000;i++){provider.recordResult("internal:"+i,true,"retire");provider.recordResult("internal:"+i,false,"late");}
    check("Internal completion and late callbacks never accumulate",provider.jobs.size()==40&&provider.jobs.keySet().stream().noneMatch(id->id.startsWith("internal:")));
    provider.recordResult("unknown",true,"late");check("Unknown retired completion cannot create a record",!provider.jobs.containsKey("unknown"));
    String first=provider.jobs.get("external-0").toString();provider.recordResult("external-0",false,"late failure");check("External completion is immutable after publication",first.equals(provider.jobs.get("external-0").toString()));
    provider.jobs.put("running",J.obj("done",false));android.os.SystemClock.now=1000+NetworkUiProvider.JOB_RETENTION-1;provider.pruneJobs();
    check("Every external result remains readable through retention window",provider.jobs.size()==41);
    android.os.SystemClock.now++;provider.pruneJobs();check("Expired completions retire without deleting active work",provider.jobs.size()==1&&provider.jobs.containsKey("running"));
    provider.recordResult("external-0",true,"late after expiration");check("Expired callback cannot resurrect its result",provider.jobs.size()==1);
    check("Retention exceeds the actual 160 second bridge poll",NetworkUiProvider.JOB_RETENTION>160000);
    NetworkUiProvider receipts=new NetworkUiProvider();receipts.jobs.put("result",J.obj("done",false));JSONObject operation=J.obj("candidateId","candidate-a","savedRevision",7,"applicationState","pending");receipts.recordResult("result",true,"saved",operation);operation.put("candidateId","new-candidate");
    check("Operation outcome is frozen atomically with job completion",receipts.jobs.get("result").optBoolean("done")&&receipts.jobs.get("result").optJSONObject("operationResult").optString("candidateId").equals("candidate-a"));
    receipts.recordResult("result",false,"late",J.obj("candidateId","late"));check("Late completion cannot replace an operation outcome",receipts.jobs.get("result").optJSONObject("operationResult").optString("candidateId").equals("candidate-a"));
    receipts.jobs.remove("result");receipts.recordResult("result",true,"retired",operation);check("An outcome-bearing callback cannot resurrect a retired job",receipts.jobs.isEmpty());
    providerObservation();concurrentRetirement();
    System.out.println(J.obj("status","passed","passed",checks.length(),"checks",checks,"actualAndroidExecution",false,"actualProviderInvocation",false,"productionRetryClass",true,"productionJobMethodsExtractedVerbatim",true,"productionObserverMethodsExtractedVerbatim",true,"twoActualThreads",true));
  }
}

final class PendingHandler {
  final java.util.List<Runnable> queued=new java.util.ArrayList<>();
  void removeCallbacks(Runnable action){queued.removeIf(item->item==action);}
  void post(Runnable action){queued.add(action);}
}
