package local.pocketchat;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.json.*;

/** Chromium provider main-loop and persistence boundaries, without Android or Gecko. */
class Looper {static final Object MAIN=new Object();static Object myLooper(){return MAIN;}static Object getMainLooper(){return MAIN;}}
class SystemClock {static long elapsedRealtime(){return 1;}}
class Handler {void post(Runnable work){work.run();}}
class NativeNetwork {
  boolean starting,measuringLatency;
  static final NativeNetwork NETWORK=new NativeNetwork();
  static NativeNetwork peek(){return NETWORK;}
  static NativeNetwork get(Object profile){return NETWORK;}
}
class WindowNetworkState {static void save(Object profile,NativeNetwork network){}}
class NetworkCatalog {static void put(JSONObject value,String key,Object field){try{value.put(key,field);}catch(JSONException e){throw new IllegalArgumentException(e);}}}
class NetworkUiProvider {
  final Map<String,RequestBinding> bindings=new HashMap<>();final Map<String,Object> choices=new HashMap<>(),manualRetries=new HashMap<>();
  final ConcurrentHashMap<String,JSONObject> jobs=new ConcurrentHashMap<>();final Handler main=new Handler();final Object profile=new Object();
  final java.util.concurrent.Executor io=Runnable::run;boolean maintenanceStopped,applying;String activeApply="";Transition activeTransition;
  static class RequestBinding {JSONObject outcome;RequestBinding(JSONObject value){outcome=value;}}
  static class Transition {
    final String id;Transition(String id){this.id=id;}
    ChromiumRouteLease.Handle routeChange;
    boolean cancelled,fenced;String waitReason="";long revision;
  }
  boolean saving;long saveRevision;int commits,deferrals;
  static JSONObject operationOutcome(RequestBinding binding,Transition transition,String id,String message){return binding.outcome;}
  boolean currentEnvironment(Transition transition){return true;}
  boolean leaseHeld(){return ChromiumRouteLease.held();}
  ChromiumRouteLease.Handle tryLeaseChange(){return ChromiumRouteLease.tryChange();}
  void deferTransition(Transition transition){deferrals++;}
  void commitTransition(Transition transition){commits++;}
  static final class DeferredTransition extends Exception {}
  @PRODUCTION_OWNS@
  @PRODUCTION_IDLE@
  @PRODUCTION_INTERNAL@
  @PRODUCTION_RECORD@
  @PRODUCTION_CAPTURE@
  @PRODUCTION_GATE@
  @PRODUCTION_FINISH@
}
class NetworkSafeIdleIntegrationActivity {
  final PhaseProvider provider=new PhaseProvider();
  final Map<String,NetworkUiProvider.Transition> caseOwners=new LinkedHashMap<>();final Map<String,JSONObject> caseCompletions=new LinkedHashMap<>();
  final JSONArray applicationResults=new JSONArray(),applicationDirectJobs=new JSONArray(),applicationCallbackEvents=new JSONArray();
  final Set<String> applicationDirectIds=new LinkedHashSet<>();int applicationCallbackCount;String caseName="complete-late-save",job="";
  final JSONArray events=new JSONArray();boolean settingsInternalMode,settingsApplicationMode;
  void event(String kind,JSONObject value){events.put(J.obj("kind",kind,"value",J.parse(value.toString())));}
  final class PhaseProvider extends NetworkUiProvider {
    @FIXTURE_RECORD@
  }
  @FIXTURE_INTERNAL@
  @FIXTURE_OWNER@
  // The original collector tested Gecko touch ownership. A Chromium transition
  // owns a route-change handle until finish(), before its receipt is published.
  JSONObject completionState(String id,NetworkUiProvider.Transition owner){
    return J.obj("ownerId",owner.id,"ownerToken",System.identityHashCode(owner),
        "released",owner.routeChange==null&&ChromiumRouteLease.snapshot().changes==0,
        "retired",owner.cancelled&&provider.activeTransition==null&&provider.activeApply.isEmpty()&&!provider.applying,
        "job",J.parse(provider.jobs.get(id).toString()));
  }
  void validate(JSONObject completion){
    NetworkUiProvider.Transition original=caseOwner(job),current=provider.activeTransition;
    if(completion==null||!job.equals(completion.optString("ownerId"))||
        completion.optInt("ownerToken")!=System.identityHashCode(original)||!completion.optBoolean("released")||
        !completion.optBoolean("retired")||!completion.optJSONObject("job").optBoolean("done"))
      throw new IllegalStateException("Missing or invalid original completion proof");
    if(current!=null&&(current==original||!internalJobId(current.id)||!provider.owns(current)||
        current.routeChange==null||current.routeChange.closed||!current.fenced))
      throw new IllegalStateException("Unexpected later owner");
    if(ChromiumRouteLease.snapshot().changes!=(current==null?0:1))
      throw new IllegalStateException("Unowned route change");
  }
}
class FenceCompletionHost {
  static int checks;
  static void check(String name,boolean value){checks++;if(!value)throw new AssertionError(name);}
  static void rejected(String name,Runnable action){boolean refused=false;try{action.run();}catch(IllegalStateException error){refused=true;}check(name,refused);}
  static NetworkUiProvider.Transition acquire(NetworkSafeIdleIntegrationActivity a,String id)throws Exception{
    NetworkUiProvider.Transition t=new NetworkUiProvider.Transition(id);
    a.provider.activeTransition=t;a.provider.activeApply=id;a.provider.applying=true;
    int before=a.provider.commits;
    a.provider.captureTransition(t);
    check("Idle capture dispatched one commit",a.provider.commits==before+1);
    a.provider.commitGate(t);
    check("Owner acquired the Chromium change barrier",t.fenced&&t.routeChange!=null&&ChromiumRouteLease.snapshot().changes==1);
    check("Browser cannot enter a route being replaced",ChromiumRouteLease.acquireSurface()==null);
    return t;
  }
  static NetworkSafeIdleIntegrationActivity setup()throws Exception{
    NetworkSafeIdleIntegrationActivity a=new NetworkSafeIdleIntegrationActivity();
    a.job="d78123d5-6172-4d73-9b90-3387794fb48c";
    NetworkUiProvider.Transition original=acquire(a,a.job);
    a.caseOwners.put(a.job,original);
    a.provider.jobs.put(a.job,J.obj("done",false));
    a.provider.bindings.put(a.job,new NetworkUiProvider.RequestBinding(J.obj("savedRevision",6)));
    a.provider.finish(a.job,true,"saved pending");
    JSONObject receipt=a.caseCompletions.get(a.job);
    check("Completion callback saw finished direct receipt",receipt.getJSONObject("job").getBoolean("done"));
    check("Completion callback saw released route",receipt.getBoolean("released"));
    check("Completion callback saw retired owner",receipt.getBoolean("retired"));
    check("Finish cleared binding",!a.provider.bindings.containsKey(a.job));
    return a;
  }
  public static void main(String[] args)throws Exception{
    String mode=args[0];
    NetworkSafeIdleIntegrationActivity a=setup();
    JSONObject completion=a.caseCompletions.get(a.job);
    try{
      if(mode.equals("closed")){
        a.validate(completion);
        try(ChromiumRouteLease.Handle surface=ChromiumRouteLease.acquireSurface()){
          check("New browser may enter the released route",surface!=null);
          NetworkUiProvider.Transition t=new NetworkUiProvider.Transition("internal:blocked");
          a.provider.activeTransition=t;a.provider.activeApply=t.id;
          a.provider.captureTransition(t);
          check("Active browser defers capture",a.provider.deferrals==1&&ChromiumRouteLease.REASON.equals(t.waitReason));
          try{a.provider.commitGate(t);throw new AssertionError("Commit passed busy route");}
          catch(NetworkUiProvider.DeferredTransition expected){check("Busy route cannot acquire change",t.routeChange==null&&!t.fenced);}
        }
      }else if(mode.equals("interleave")){
        NetworkUiProvider.Transition next=acquire(a,"internal:later");
        a.validate(completion);
        check("A different internal owner holds the live barrier",next!=a.caseOwner(a.job)&&!next.routeChange.closed);
        check("Original receipt not replaced",completion.getJSONObject("job").getJSONObject("operationResult").getInt("savedRevision")==6);
      }else if(mode.equals("wrong-owner")){
        NetworkCatalog.put(completion,"ownerId","internal:wrong");
        rejected("Wrong owner rejected",()->a.validate(completion));
      }else if(mode.equals("missing-proof")){
        rejected("Missing proof rejected",()->a.validate(null));
      }else if(mode.equals("unowned-global")){
        try(ChromiumRouteLease.Handle unknown=ChromiumRouteLease.tryChange()){
          rejected("Unowned lease rejected",()->a.validate(completion));
        }
      }else if(mode.equals("direct-later")){
        acquire(a,"unregistered-direct");
        rejected("Unknown later direct rejected",()->a.validate(completion));
      }
      else if(mode.equals("callbacks")){
        a.settingsInternalMode=true;a.caseOwners.clear();a.caseCompletions.clear();
        for(int i=0;i<4;i++){String id="direct-"+i;a.applicationDirectIds.add(id);a.applicationDirectJobs.put(id);a.provider.jobs.put(id,J.obj("done",false));a.provider.recordResult(id,i<2,"controlled",J.obj("savedRevision",i==3?6:i+1));}
        a.provider.recordResult("internal:later",true,"controlled",J.obj("savedRevision",8));
        check("all callbacks retained",a.applicationCallbackCount==5&&a.applicationCallbackEvents.length()==5);
        check("only admitted direct receipts canonical",a.applicationResults.length()==4);
        check("later revision cannot backdate direct",a.applicationResults.getJSONObject(3).getJSONObject("operationResult").getInt("savedRevision")==6);
        a.provider.recordResult("unknown-direct",false,"controlled",null);check("unknown direct remains raw evidence",a.applicationCallbackCount==6&&a.applicationResults.length()==4);
        a.provider.recordResult("direct-0",true,"controlled",J.obj("savedRevision",99));check("duplicate direct not deduplicated",a.applicationResults.length()==5);
      }else throw new AssertionError("Unknown mode");
      System.out.println(J.obj("status","passed","mode",mode,"checks",checks,"completionProof",completion,"callbackEvents",a.applicationCallbackEvents));
    }finally{
      NetworkUiProvider.Transition current=a.provider.activeTransition;
      if(current!=null)a.provider.finish(current.id,true,"cleanup");
      check("No leaked route changes",ChromiumRouteLease.snapshot().changes==0);
    }
  }
}
