package local.pocketchat;
import android.content.*;import android.database.Cursor;import android.net.Uri;import android.os.*;
import org.json.*;import java.util.*;import java.util.concurrent.*;import java.nio.charset.StandardCharsets;
/** Private UI-to-profile bridge. Each provider runs in the existing profile's own process. */
public class NetworkUiProvider extends ContentProvider {
  Context profile;AppUpdateRoute.Server updateRoutes;final Handler main=new Handler(Looper.getMainLooper());final Map<String,JSONObject> jobs=new ConcurrentHashMap<>();boolean applying,saving,drainReading;volatile boolean maintenanceStopped;long drainRevision,saveRevision;String activeApply="";volatile String modelProof="";volatile Transition activeTransition;final Runnable drain=()->{pruneJobs();drainPending();};final ExecutorService io=Executors.newSingleThreadExecutor();
  @android.annotation.SuppressLint("StaticFieldLeak") // Process-lifetime provider backed by the application profile.
  static volatile NetworkUiProvider instance;
  static void chromiumRouteReady(){
    NetworkUiProvider provider=instance;
    if(provider!=null)provider.main.post(provider.pendingWake);
  }
  long chromiumRevision=-1;boolean chromiumUnavailable;
  static void chromiumLeaseChanged(){NetworkUiProvider provider=instance;if(provider!=null){ChromiumRouteLease.Snapshot state=ChromiumRouteLease.snapshot(Profiles.processSlot());provider.main.post(()->provider.observeChromiumLease(state));}}
  void observeChromiumLease(){observeChromiumLease(ChromiumRouteLease.snapshot(Profiles.processSlot()));}
  void observeChromiumLease(ChromiumRouteLease.Snapshot state){
    if(maintenanceStopped||state.revision<=chromiumRevision)return;
    boolean unavailable=state.held()||state.changes>0,released=chromiumUnavailable&&!unavailable;chromiumRevision=state.revision;chromiumUnavailable=unavailable;
    retry.observe("chromium:"+state.revision,!unavailable);if(released){main.removeCallbacks(pendingWake);main.post(pendingWake);}
  }
  boolean leaseHeld(){return ChromiumRouteLease.held(profile,Profiles.slot(profile));}
  ChromiumRouteLease.Handle tryLeaseChange(){return ChromiumRouteLease.tryChange(profile,Profiles.slot(profile));}
  final Map<String,Choice> choices=new HashMap<>();final Set<String> manualRetries=new HashSet<>();
  static final class Choice {final String token;final RequestBinding binding;final String action,baseline;final JSONObject candidate;final long revision;Choice(RequestBinding binding,String action,JSONObject candidate,String baseline,long revision){token=UUID.randomUUID().toString();this.binding=binding;this.action=action;this.candidate=J.parse(candidate.toString());this.baseline=baseline;this.revision=revision;}}
  static final long JOB_RETENTION=300000;static final int MAX_JOBS=128;
  final NetworkApplyRetry retry=new NetworkApplyRetry();final Map<String,RequestBinding> bindings=new HashMap<>();
  final Runnable pendingWake=this::drainPending;
  static final class RequestBinding {
    final EnvironmentSpec.Identity identity;final String snapshot;final NetworkApplicationReceipt receipt;final boolean saveRequest;JSONObject outcome;
    RequestBinding(EnvironmentSpec.Identity identity,String snapshot){this(identity,snapshot,null,false);}
    RequestBinding(EnvironmentSpec.Identity identity,String snapshot,NetworkApplicationReceipt receipt){this(identity,snapshot,receipt,true);}
    RequestBinding(EnvironmentSpec.Identity identity,String snapshot,NetworkApplicationReceipt receipt,boolean saveRequest){this.identity=identity;this.snapshot=snapshot;this.receipt=receipt;this.saveRequest=saveRequest;}
    String key(){return identity.environmentId+":"+identity.generation+":"+NativeNetwork.hash(snapshot);}
  }
  static boolean internalJob(String id){return id.startsWith("internal:");}
  void pruneJobs(){long now=SystemClock.elapsedRealtime();jobs.entrySet().removeIf(row->row.getValue().optBoolean("done")&&row.getValue().has("finishedAt")&&now-row.getValue().optLong("finishedAt")>=JOB_RETENTION);}
  void recordResult(String id,boolean ok,String message){recordResult(id,ok,message,null);}
  void recordResult(String id,boolean ok,String message,JSONObject operationResult){
    if(internalJob(id)){jobs.remove(id);return;}
    // Binder admission may prune concurrently with a main-thread completion.
    // Update only an extant receipt atomically; a retired ID can never reappear.
    final JSONObject frozen=operationResult==null?new JSONObject():J.parse(operationResult.toString());
    jobs.computeIfPresent(id,(key,old)->old.optBoolean("done")?old:J.obj("done",true,"ok",ok,"message",message,"finishedAt",SystemClock.elapsedRealtime(),"operationResult",frozen,"recoveryRequired",frozen.optBoolean("recoveryRequired")));
  }
  public static class Profile1 extends NetworkUiProvider{}public static class Profile2 extends NetworkUiProvider{}public static class Profile3 extends NetworkUiProvider{}public static class Profile4 extends NetworkUiProvider{}public static class Profile5 extends NetworkUiProvider{}public static class Profile6 extends NetworkUiProvider{}public static class Profile7 extends NetworkUiProvider{}
  @Override public boolean onCreate(){profile=Profiles.context(getContext(),Profiles.processSlot());updateRoutes=new AppUpdateRoute.Server(profile);instance=this;if(Profiles.processSlot()==0){ChromiumRouteLease.addListener(0,NetworkUiProvider::chromiumLeaseChanged);observeChromiumLease();}return true;}
  @Override public Bundle call(String method,String arg,Bundle extras){
    if(Binder.getCallingUid()!=android.os.Process.myUid())throw new SecurityException();Bundle result=new Bundle();
    if("chromiumLease".equals(method)){
      String op=extras==null?"":extras.getString("op","");
      int targetSlot=extras==null?0:extras.getInt("slot",0);
      if("held".equals(op)){result.putBoolean("held",ChromiumRouteLease.held(targetSlot));}
      else if("tryChange".equals(op)){result.putLong("token",ChromiumRouteLease.acquireRemoteChange(targetSlot));}
      else if("releaseChange".equals(op)){ChromiumRouteLease.releaseRemoteChange(extras==null?0L:extras.getLong("token",0L));result.putBoolean("ok",true);}
      return result;
    }
    if("chromiumSlotStatus".equals(method)){
      int targetSlot=extras==null?0:extras.getInt("slot",0);
      return ChromiumRuntime.slotStatusBundle(profile,targetSlot);
    }
    if("chromiumRouteReady".equals(method)||"chromiumLeaseReleased".equals(method)){
      if(!maintenanceStopped)main.post(()->{
        retry.clear();
        main.removeCallbacks(pendingWake);
        drainPending();
      });
      result.putBoolean("ok",true);return result;
    }
    if("deleteCefriumProfile".equals(method)){
      if(extras==null)throw new IllegalArgumentException();
      EnvironmentSpec.Identity older=new EnvironmentSpec.Identity(extras.getInt("slot",-1),extras.getInt("generation",-1),extras.getString("environmentId",""));
      CefriumEngine.DeleteOutcome outcome=new CefriumEngine.DeleteOutcome(false,false);
      try{outcome=CefriumEngine.deleteLiveProfileAsync(profile,older);}catch(Exception ignored){}
      result.putBoolean("deleted",outcome.ok);
      result.putBoolean("deferredOnDisk",outcome.deferredOnDisk);
      return result;
    }
    if("stopChromiumSlot".equals(method)){
      int targetSlot=extras==null?-1:extras.getInt("slot",-1);
      if(targetSlot>=0&&targetSlot<Profiles.MAX){
        Runnable stopTask=()->{CefriumEngine.closeSlotSessions(targetSlot);ChromiumRuntime.stopSlot(targetSlot);};
        if(Looper.myLooper()==Looper.getMainLooper()){stopTask.run();}
        else{
          CountDownLatch latch=new CountDownLatch(1);
          main.post(()->{try{stopTask.run();}finally{latch.countDown();}});
          try{latch.await(5,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
        }
      }
      result.putBoolean("stopped",true);return result;
    }
    if("chromiumRouteCurrent".equals(method)){
      if(extras==null){result.putBoolean("current",false);return result;}
      EnvironmentSpec.Identity target=new EnvironmentSpec.Identity(extras.getInt("slot",-1),extras.getInt("generation",-1),extras.getString("environmentId",""));
      result.putBoolean("current",ChromiumRuntime.currentRoute(profile,target));return result;
    }
    if("chromiumRouteRefresh".equals(method)){
      int targetSlot=extras==null?-1:extras.getInt("slot",-1);
      ChromiumRuntime active=ChromiumRuntime.owner(targetSlot);
      if(active!=null&&!active.closed){active.changedRoute();result.putBoolean("refreshed",true);}
      else result.putBoolean("refreshed",false);
      return result;
    }
    if("startChromiumInternal".equals(method)){
      if(extras==null){result.putBoolean("ok",false);result.putString("message","环境参数无效");return result;}
      EnvironmentSpec.Identity target=new EnvironmentSpec.Identity(extras.getInt("slot",-1),extras.getInt("generation",-1),extras.getString("environmentId",""));
      try{EnvironmentSpecRuntime.requireIdentity(profile,target);}catch(Exception changed){result.putBoolean("ok",false);result.putString("message","环境已变化，请重新打开");return result;}
      NativeNetwork n=NativeNetwork.get(profile);
      if(n.recoveryBlocked){result.putBoolean("ok",false);result.putString("message","固定出口尚未确认，请先检查环境网络");return result;}
      CountDownLatch latch=new CountDownLatch(1);
      java.util.concurrent.atomic.AtomicBoolean startedOk=new java.util.concurrent.atomic.AtomicBoolean();
      java.util.concurrent.atomic.AtomicReference<String> startMsg=new java.util.concurrent.atomic.AtomicReference<>("内置网络尚未通过线路核验");
      main.post(()->n.start((ok,text)->{startedOk.set(ok);if(text!=null&&!text.isEmpty())startMsg.set(text);latch.countDown();}));
      try{latch.await(30,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
      NativeNetwork.ExitRouteReceipt receipt=n.verifiedRoute;
      boolean usable=startedOk.get()&&receipt!=null&&n.ready&&!n.starting&&!n.recoveryBlocked&&n.connectionAdmission().usable();
      result.putBoolean("ok",usable);
      result.putString("message",usable?n.message:startMsg.get());
      if(usable){
        result.putInt("proxyPort",receipt.proxy);
        result.putString("generation",n.coreGeneration);
        result.putString("exitIp",n.exitIp==null?"":n.exitIp);
        result.putLong("verifiedAt",n.lastVerified);
        result.putBoolean("degraded",n.connectionAdmission()==NetworkHealthPolicy.Admission.DEGRADED_VERIFICATION);
        result.putString("entry",n.currentEntry==null?"":n.currentEntry);
        fillInternalLatency(result,n,true,profile);
      }
      return result;
    }
    if("chromiumInternalStatus".equals(method)){
      NativeNetwork n=NativeNetwork.peek();
      if(n==null||!n.ready||n.starting||n.recoveryBlocked||!n.connectionAdmission().usable()){
        result.putBoolean("ok",false);
        return result;
      }
      boolean refresh=extras!=null&&extras.getBoolean("refresh",true);
      result.putBoolean("ok",true);
      result.putString("exitIp",n.exitIp==null?"":n.exitIp);
      result.putBoolean("degraded",n.connectionAdmission()==NetworkHealthPolicy.Admission.DEGRADED_VERIFICATION);
      result.putString("entry",n.currentEntry==null?"":n.currentEntry);
      fillInternalLatency(result,n,refresh,profile);
      return result;
    }
    if("chromiumNetworkSwitch".equals(method)){
      NativeNetwork n=NativeNetwork.peek();
      if(n!=null)n.onUnderlyingNetworkChanged();
      result.putBoolean("ok",n!=null);
      return result;
    }
    if("stopForDelete".equals(method)||"stopForReset".equals(method)){
      int targetSlot=Profiles.slot(profile);
      if(!ProfileCatalog.get(profile).item(targetSlot).optBoolean("stopForReset".equals(method)?"resetting":"deleting"))throw new IllegalStateException();
      if(targetSlot>0){
        try{Bundle stopArgs=new Bundle();stopArgs.putInt("slot",targetSlot);Profiles.global(profile).getContentResolver().call(NetworkBridge.uri(profile,0),"stopChromiumSlot",null,stopArgs);}catch(RuntimeException ignored){}
      }
      java.util.concurrent.CountDownLatch stopped=new java.util.concurrent.CountDownLatch(1);java.util.concurrent.atomic.AtomicBoolean confirmed=new java.util.concurrent.atomic.AtomicBoolean();main.post(()->{maintenanceStopped=true;ChromiumRuntime.stopSlot(targetSlot);main.removeCallbacks(drain);main.removeCallbacks(pendingWake);retry.clear();bindings.clear();jobs.clear();drainRevision++;saveRevision++;Transition transition=activeTransition;if(transition!=null)transition.cancelled=true;NativeNetwork n=NativeNetwork.get(profile);n.cancelMaintenance();io.execute(()->n.worker.execute(()->{try{confirmed.set(n.stopNow());}finally{stopped.countDown();}}));});
      try{if(!stopped.await(20,java.util.concurrent.TimeUnit.SECONDS))throw new IllegalStateException("停止环境超时");}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}if(!confirmed.get()||NativeNetwork.get(profile).coreAlive())throw new IllegalStateException("独立网络尚未停止，请重试删除");result.putBoolean("stopped",true);return result;
    }
    if(maintenanceStopped||!ProfileCatalog.get(profile).available(Profiles.slot(profile))){result.putInt("slot",Profiles.slot(profile));result.putBoolean("ready",false);result.putBoolean("valid",false);result.putString("message","此环境正在维护，完成后可重新打开");result.putString("json",J.obj("connected",false,"done",true,"ok",false,"message","此环境正在维护").toString());return result;}
    if("saveBrowserHome".equals(method)){
      try{
        String normalized=BrowserPreferences.normalizeHome(arg);
        boolean ok=profile.getSharedPreferences("chat",Context.MODE_PRIVATE).edit().putString(BrowserPreferences.KEY_HOME,normalized).commit();
        ProfileChatPrefs.invalidate(Profiles.slot(profile));
        result.putBoolean("ok",ok);
      }catch(RuntimeException invalid){result.putBoolean("ok",false);}
      return result;
    }
    if("saveBrowserRestoreTabs".equals(method)){
      try{
        boolean val=extras==null||extras.getBoolean("value",true);
        boolean ok=profile.getSharedPreferences("chat",Context.MODE_PRIVATE).edit().putBoolean(BrowserPreferences.KEY_RESTORE_TABS,val).commit();
        ProfileChatPrefs.invalidate(Profiles.slot(profile));
        result.putBoolean("ok",ok);
      }catch(RuntimeException invalid){result.putBoolean("ok",false);}
      return result;
    }
    if("shareSnapshot".equals(method))return shareSnapshot(extras);
    if("updateRoute".equals(method)||"validateUpdateRoute".equals(method))return updateRoutes.response(extras,"validateUpdateRoute".equals(method));
    if("state".equals(method)){NativeNetwork n=NativeNetwork.peek();JSONObject state=WindowNetworkState.live(profile,n);NetworkCatalog.put(state,"configurationHash",NetworkChanges.hash(profile));result.putString("json",state.toString());return result;}
    if("entryLatencies".equals(method)){NativeNetwork n=NativeNetwork.peek();RouteQuality rq=n!=null?n.quality:new RouteQuality(profile);result.putString("json",rq.snapshotForSubscription(arg==null?"":arg,System.currentTimeMillis()).toString());return result;}
    if("entryPool".equals(method)){NativeNetwork n=NativeNetwork.peek();result.putString("json",(n!=null&&n.ready?n.entryPoolSnapshot():J.obj("entries",new JSONArray(),"current","","latencies",new JSONObject())).toString());return result;}
    if("job".equals(method)){JSONObject status=jobs.get(arg);result.putString("json",status==null?J.obj("done",true,"ok",false,"message","操作记录已过期").toString():status.toString());return result;}
    if("decide".equals(method)){String token=extras==null?"":extras.getString("token",""),policy=extras==null?"":extras.getString("policy","");main.post(()->resolveChoice(arg,token,policy));result.putBoolean("accepted",true);return result;}
    if(!"start".equals(method))throw new IllegalArgumentException();String action=extras==null?"":extras.getString("action","");JSONObject candidate=J.parse(extras==null?"{}":extras.getString("config","{}"));String baseline=extras==null?"":extras.getString("baseline","");
    final EnvironmentSpec.Identity expected;
    try{if(extras!=null&&extras.containsKey("expectedIdentity")){JSONObject value=new JSONObject(extras.getString("expectedIdentity",""));expected=new EnvironmentSpec.Identity(value.getInt("slot"),value.getInt("generation"),value.getString("environmentId"));EnvironmentSpecRuntime.requireIdentity(profile,expected);}else expected=null;}
    catch(Exception changed){result.putString("json",J.obj("done",true,"ok",false,"message","此环境已改变，请重新打开网络设置").toString());return result;}
    String id=UUID.randomUUID().toString();synchronized(jobs){pruneJobs();if(jobs.size()>=MAX_JOBS){result.putString("json",J.obj("done",true,"ok",false,"message","操作较多，请稍后重试；当前设置未改变").toString());return result;}jobs.put(id,J.obj("done",false));}main.post(()->{
      if("retryApplication".equals(action))retryApplication(id,candidate,expected);
      else request(id,action,candidate,baseline,false,-1,"",expected);
    });result.putString("id",id);return result;
  }
  Bundle shareSnapshot(Bundle extras){
    Bundle response=new Bundle();try{
      NetworkSharePreparation.Request request=NetworkSharePreparation.readRequest(new JSONObject(extras==null?"{}":extras.getString("request","{}")));
      EnvironmentSpecRuntime.requireIdentity(profile,request.owner);if(request.owner.slot!=Profiles.slot(profile))throw NetworkSharePreparation.fail("CONFIG_READ","OWNER_CHANGED","");
      NativeNetwork network=null;NetworkCoreApplication proof=null;
      if("running".equals(request.source)){
        network=NativeNetwork.peek();if(network==null)throw NetworkSharePreparation.fail("CONFIG_READ","ABSENT","");
        proof=NetworkCoreApplication.observed(network);if(proof==null||!request.owner.equals(proof.identity))throw NetworkSharePreparation.fail("CONFIG_READ","ABSENT","");
        if(!NetworkShareSelection.runningMatches(profile,request,proof))throw NetworkSharePreparation.fail("CONFIG_READ","VERSION_CHANGED","");
      }
      NetworkSharePreparation.Frozen frozen=NetworkShareSelection.capture(profile,request);
      if(!NetworkShareSelection.current(profile,request)||proof!=null&&(!proof.current(network)||!NetworkShareSelection.runningMatches(profile,request,proof)))throw NetworkSharePreparation.fail("CONFIG_READ","VERSION_CHANGED","");
      response.putParcelable("snapshot",NetworkShareTransfer.write(frozen,io));response.putString("requestId",request.id);
    }catch(NetworkSharePreparation.Failure failure){response.putString("failure",failure.json().toString());}catch(Exception unavailable){response.putString("failure",NetworkSharePreparation.fail("CONFIG_READ","UNREADABLE","").json().toString());}return response;
  }
  void finish(String id,boolean ok,String message){
    if(maintenanceStopped)return;if(Looper.myLooper()!=Looper.getMainLooper()){main.post(()->finish(id,ok,message));return;}
    RequestBinding binding=bindings.get(id);if(binding!=null)binding.outcome=operationOutcome(binding,activeTransition,id,message);
    choices.remove(id);manualRetries.remove(id);
    if(id.equals(activeApply)){Transition transition=activeTransition;applying=false;activeApply="";if(transition!=null){transition.cancelled=true;activeTransition=null;if(transition.routeChange!=null){transition.routeChange.close();transition.routeChange=null;}}}
    NativeNetwork network=NativeNetwork.peek();WindowNetworkState.save(profile,network);
    recordResult(id,ok,message,binding==null?null:binding.outcome);bindings.remove(id);
  }
  static JSONObject operationOutcome(RequestBinding binding,Transition transition,String id,String message){
    if(binding==null||!binding.saveRequest)return null;if(binding.outcome!=null)return binding.outcome;
    if(binding.receipt==null)return NetworkApplicationReceipt.failed(binding.identity,message);
    if(transition!=null&&id.equals(transition.id)){
      if(transition.cancellationConfirmed)return binding.receipt.cancelled(message);
      if(transition.cancelledByUser)return binding.receipt.unconfirmed("session",message);
      if(transition.confirmed)return binding.receipt.unconfirmed("next-session",message);
    }
    return binding.receipt.pending(message);
  }
  boolean busy(NativeNetwork network){return leaseHeld()||applying||network!=null&&(network.starting||network.measuringLatency);}
  void request(String id,String action,JSONObject candidate,String baseline){request(id,action,candidate,baseline,false);}
  void request(String id,String action,JSONObject candidate,String baseline,boolean deferred){request(id,action,candidate,baseline,deferred,-1,"");}
  void request(String id,String action,JSONObject candidate,String baseline,boolean deferred,int generation,String pendingSnapshot){request(id,action,candidate,baseline,deferred,generation,pendingSnapshot,null);}
  void request(String id,String action,JSONObject candidate,String baseline,boolean deferred,int generation,String pendingSnapshot,EnvironmentSpec.Identity readIdentity){
    if(maintenanceStopped||!ProfileCatalog.get(profile).available(Profiles.slot(profile))){finish(id,false,"此环境正在维护");return;}drainRevision++;
    final EnvironmentSpec.Identity expected;try{expected=readIdentity==null?ProfileCatalog.get(profile).identity(Profiles.slot(profile)):readIdentity;EnvironmentSpecRuntime.requireIdentity(profile,expected);if(generation>=0&&generation!=expected.generation)throw new java.io.IOException("此环境已删除或重新创建");}catch(Exception invalid){finish(id,false,invalid.getMessage());return;}
    bindings.put(id,new RequestBinding(expected,"",null,"apply".equals(action)||"external".equals(action)));
    if(!"apply".equals(action)&&!"external".equals(action)){operate(id,action,candidate,baseline);return;}
    long requestRevision=++saveRevision;saving=true;
    if(!deferred){modelProof="";retry.clear();main.removeCallbacks(pendingWake);for(String previous:new ArrayList<>(choices.keySet())){Choice retired=choices.remove(previous);if(retired!=null){recordResult(previous,true,"已由较新的网络设置替换",retired.binding.receipt.superseded("已由较新的网络设置替换"));bindings.remove(previous);}}}
    io.execute(()->{
      String error="",receipt="";NetworkApplicationReceipt savedResult=null;boolean superseded=false,sameGeneration=false,uncertain=false;final String[] capturedSnapshot={""};final NetworkApplicationReceipt[] capturedResult={null};final boolean[] replaced={false};try{
        JSONObject row=ProfileCatalog.get(profile).item(Profiles.slot(profile));sameGeneration=generation<0||generation==row.optInt("generation");
        EnvironmentSpecRuntime.requireIdentity(profile,expected);if(!row.optBoolean("created")||!sameGeneration)throw new java.io.IOException("此环境已删除或重新创建");
        // Save/reuse and its frozen model receipt share the existing intent lease.
        EnvironmentSpecRuntime.withIntent(profile,()->{
        // A queued read must not put an older candidate back after a newer save.
        if(deferred){replaced[0]=!EnvironmentSpecRuntime.reuseNetworkIntent(profile,expected,action,candidate,baseline,pendingSnapshot);if(!replaced[0])capturedSnapshot[0]=pendingSnapshot;}
        else{if(!baseline.equals(NetworkChanges.hash(profile)))throw new java.io.IOException("此窗口配置已变化，请重新编辑");
          NetworkChanges.validate(profile,action,candidate);Transition parent=activeTransition;JSONObject lineage=parent!=null&&!parent.confirmed&&!parent.publishedHash.isEmpty()&&parent.identity.equals(expected)&&baseline.equals(parent.publishedHash)?NetworkChanges.lineage(parent.id,parent.publishedHash,parent.baseline,parent.generation):new JSONObject();capturedSnapshot[0]=EnvironmentSpecRuntime.saveNetworkIntent(profile,expected,action,candidate,baseline,lineage);}
        if(!replaced[0])capturedResult[0]=captureSaved(expected,capturedSnapshot[0]);return null;});
        superseded=replaced[0];receipt=capturedSnapshot[0];savedResult=capturedResult[0];
      }catch(Exception e){receipt=capturedSnapshot[0];savedResult=capturedResult[0];error=!receipt.isEmpty()?"配置已保存，但版本回执暂时无法读取；可在网络面板重新检查":e.getMessage()==null?"配置未能保存":e.getMessage();uncertain=e instanceof EnvironmentSpecRuntime.IntentRecoveryRequired;}
      String observedCandidate="";if(!receipt.isEmpty())try{JSONObject pending=J.parse(receipt),marker=NetworkChanges.intent(pending);observedCandidate=marker==null?"legacy:"+NativeNetwork.hash(receipt):marker.optString("id");}catch(Exception unreadable){/* A successful write remains saved even if its version/marker cannot be reread. */}
      String failure=error,savedReceipt=receipt,savedCandidateId=observedCandidate;NetworkApplicationReceipt application=savedResult;boolean wasReplaced=superseded,recoveryRequired=uncertain;main.post(()->{
        // A newer save owns this flag and its pending candidate. Older completion
        // must neither clear that candidate nor switch back to an older route.
        if(requestRevision!=saveRevision){recordResult(id,true,"已由较新的网络设置替换",application==null?NetworkApplicationReceipt.supersededUnknown(expected,"保存状态已由较新操作替换"):application.superseded("已由较新的网络设置替换"));bindings.remove(id);return;}
        saving=false;if(wasReplaced){jobs.remove(id);bindings.remove(id);return;}if(!failure.isEmpty()){RequestBinding failedBinding=bindings.get(id);if(failedBinding!=null){if(!savedReceipt.isEmpty()){failedBinding.outcome=NetworkApplicationReceipt.savedUnconfirmed(expected,savedCandidateId,failure);}else if(recoveryRequired)failedBinding.outcome=NetworkApplicationReceipt.uncertain(expected,failure);}if(deferred){retry.defer(new RequestBinding(expected,pendingSnapshot).key(),recoveryRequired?"等待存储恢复":"待应用设置需要检查",SystemClock.elapsedRealtime());}finish(id,false,failure);return;}
        bindings.put(id,new RequestBinding(expected,savedReceipt,application));
        admitCandidate(id,action,candidate,baseline,deferred&&!manualRetries.contains(id));
      });
    });
  }
  void retryApplication(String id,JSONObject guard,EnvironmentSpec.Identity supplied){
    io.execute(()->{String error="";JSONObject queued=null;EnvironmentSpec.Identity owner=supplied;try{
      if(owner==null)owner=ProfileCatalog.get(profile).identity(Profiles.slot(profile));EnvironmentSpecRuntime.requireIdentity(profile,owner);queued=NetworkChanges.pendingStrict(profile);
      if(queued.length()==0||!guard.optString("guardCandidateId").equals(NetworkApplyCoordinator.candidateId(queued)))throw new java.io.IOException("待应用配置已变化，请重新检查");
    }catch(Exception invalid){error=invalid.getMessage()==null?"网络操作结果尚未确认":invalid.getMessage();}JSONObject pending=queued;EnvironmentSpec.Identity expected=owner;String failure=error;main.post(()->{if(!failure.isEmpty()||pending==null){finish(id,false,failure);return;}if(!pending.optString("baseline").equals(NetworkChanges.hash(profile))){recoverPublished(id,expected,pending);return;}manualRetries.add(id);request(id,pending.optString("action"),pending.optJSONObject("config"),pending.optString("baseline"),true,expected.generation,pending.toString(),expected);});});
  }
  void recoverPublished(String id,EnvironmentSpec.Identity owner,JSONObject queued){
    if(applying){finish(id,false,"另一项网络应用正在进行");return;}applying=true;activeApply=id;
    io.execute(()->{RequestBinding recovered=null;NetworkCoreApplication proof=null;JSONObject result=null;String error="";try{
      String snapshot=queued.toString();NetworkApplicationReceipt receipt=captureSaved(owner,snapshot);recovered=new RequestBinding(owner,snapshot,receipt);
      EnvironmentSpec model=new EnvironmentSpecRepository(profile).load();NativeNetwork network=NativeNetwork.peek();String activeHash=NetworkChanges.hash(profile);
      if("apply".equals(queued.optString("action"))){
        proof=NetworkCoreApplication.capture(owner,receipt.candidateId,receipt.savedRevision,activeHash,network);
        if(!receipt.matchesNetworkApplied(model,proof.receipt()))throw new java.io.IOException("当前线路与待应用配置不一致");
        NetworkApplyCoordinator.RuntimeBinding expected=new NetworkApplyCoordinator.RuntimeBinding(owner,receipt.candidateId,receipt.savedRevision,snapshot,activeHash,proof.configuration,false,proof.route.generation);
        result=EnvironmentSpecRuntime.recordNetworkApplication(profile,expected,proof);
      }else{
        if(!ChromiumRuntime.currentRoute(profile,owner))throw new java.io.IOException("打开此环境后，等待 Chromium 确认线路");
        EnvironmentSpec.NetworkBinding actual=EnvironmentSpecRuntime.binding(owner,"external",new JSONObject(),
          profile.getSharedPreferences("chat",0).getString("proxy",""));
        result=receipt.appliedChromiumRoute(model,actual);
      }
    }catch(Exception unavailable){error=unavailable.getMessage()==null?"应用结果尚未确认":unavailable.getMessage();}RequestBinding binding=recovered;NetworkCoreApplication accepted=proof;JSONObject outcome=result;String failure=error;main.post(()->{
      if(!id.equals(activeApply)){recordResult(id,false,"本次核验已由较新的操作替换");return;}if(binding==null||!failure.isEmpty()){if(binding!=null){bindings.put(id,binding);binding.outcome=binding.receipt.unconfirmed("core",failure);}finish(id,false,failure);return;}
      bindings.put(id,binding);NativeNetwork network=NativeNetwork.peek();
      if(accepted!=null&&(network==null||!accepted.current(network))){binding.outcome=binding.receipt.unconfirmed("core","当前连接已变化");finish(id,false,"当前连接已变化，请重试核验");return;}
      io.execute(()->{String cleanup="";try{EnvironmentSpecRuntime.withIntent(profile,()->{EnvironmentSpecRuntime.requireIdentity(profile,owner);if(accepted==null&&!ChromiumRuntime.currentRoute(profile,owner))throw new java.io.IOException("Chromium 线路已变化，请重新核验");if(!NetworkChanges.clearIfCurrent(profile,binding.snapshot))throw new java.io.IOException("应用记录清理尚未确认");try{NetworkShareSelection.savedActive(profile,owner,network==null?new SecretStore(profile).settings():network.settings,new EnvironmentSpecRepository(profile).load());}catch(Exception ignored){}return null;});}catch(Exception unavailable){cleanup=unavailable.getMessage()==null?"应用记录尚未确认":unavailable.getMessage();}String pendingError=cleanup;main.post(()->{binding.outcome=pendingError.isEmpty()?outcome:binding.receipt.unconfirmed("core",pendingError);finish(id,pendingError.isEmpty(),pendingError.isEmpty()?"已应用":"网络已连接，应用记录待确认");});});
    });});
  }
  void admitCandidate(String id,String action,JSONObject candidate,String baseline,boolean automatic){
    if(!bindings.containsKey(id))return;
    if(leaseHeld()){selectPolicy(id,action,candidate,baseline,NetworkApplyCoordinator.DEFER);return;}
    if(automatic)operate(id,action,candidate,baseline);
    else selectPolicy(id,action,candidate,baseline,NetworkApplyCoordinator.AUTO);
  }
  void requireChoice(String id,String action,JSONObject candidate,String baseline,String reason){
    RequestBinding binding=bindings.get(id);if(binding==null||choices.containsKey(id))return;Choice choice=new Choice(binding,action,candidate,baseline,saveRevision);choices.put(id,choice);
    JSONObject descriptor=J.obj("operationId",id,"token",choice.token,"environmentId",binding.identity.environmentId,"generation",binding.identity.generation,"slot",binding.identity.slot,"candidateId",binding.receipt.candidateId,"savedRevision",binding.receipt.savedRevision,"reason",reason);
    jobs.computeIfPresent(id,(key,old)->J.obj("done",false,"phase","choice-required","choice",descriptor));
  }
  void resolveChoice(String id,String token,String policy){
    Choice choice=choices.get(id);if(choice==null||!choice.token.equals(token)||choice.revision!=saveRevision||bindings.get(id)!=choice.binding)return;
    if(!NetworkApplyCoordinator.IMMEDIATE.equals(policy)&&!NetworkApplyCoordinator.DEFER.equals(policy))return;
    choices.remove(id);jobs.computeIfPresent(id,(key,old)->J.obj("done",false,"phase","applying"));selectPolicy(id,choice.action,choice.candidate,choice.baseline,policy);
  }
  void selectPolicy(String id,String action,JSONObject candidate,String baseline,String policy){
    RequestBinding binding=bindings.get(id);if(binding==null)return;long revision=saveRevision;String applicationPolicy=leaseHeld()?NetworkApplyCoordinator.DEFER:policy;
    io.execute(()->{String selected="",error="";try{selected=EnvironmentSpecRuntime.selectNetworkApplicationPolicy(profile,binding.identity,binding.snapshot,binding.receipt.candidateId,applicationPolicy);}catch(Exception failure){error=failure.getMessage()==null?"网络操作结果尚未确认":failure.getMessage();}String snapshot=selected,failure=error;main.post(()->{
      if(bindings.get(id)!=binding||revision!=saveRevision){finish(id,false,"本次应用已由较新的设置替换");return;}
      if(!failure.isEmpty()){binding.outcome=binding.receipt.unconfirmed("core",failure);finish(id,false,failure);return;}
      bindings.put(id,new RequestBinding(binding.identity,snapshot,binding.receipt));
      if(NetworkApplyCoordinator.DEFER.equals(applicationPolicy)){waitSaved(id,"等待回复和文件操作结束");return;}operate(id,action,candidate,baseline);
    });});
  }
  void waitSaved(String id,String reason){boolean chromium=leaseHeld();if(chromium)reason=ChromiumRouteLease.REASON;RequestBinding binding=bindings.get(id);if(binding!=null)retry.defer(binding.key(),reason,SystemClock.elapsedRealtime());finish(id,true,chromium?"网络设置已保存；"+reason:"网络设置已保存，"+reason+"后自动应用");}
  NetworkApplicationReceipt captureSaved(EnvironmentSpec.Identity expected,String snapshot)throws Exception{
    EnvironmentSpecRuntime.requireIdentity(profile,expected);JSONObject pending=NetworkChanges.pendingStrict(profile);
    if(snapshot.isEmpty()||!snapshot.equals(pending.toString())||!NetworkChanges.identityMatches(pending,expected.json()))throw new java.io.IOException("保存结果已变化，请重新读取网络设置");
    JSONObject marker=NetworkChanges.intent(pending),config=pending.getJSONObject("config");String candidateId=marker==null?"legacy:"+NativeNetwork.hash(snapshot):marker.getString("id");
    String mode="external".equals(pending.optString("action"))?"external":"internal";
    EnvironmentSpec model=new EnvironmentSpecRepository(profile).load();NetworkApplicationReceipt result=NetworkApplicationReceipt.saved(expected,candidateId,model,EnvironmentSpecRuntime.binding(expected,mode,config,"external".equals(mode)?config.optString("proxy"):""));
    try{NetworkShareSelection.savedIntent(profile,expected,snapshot,model);}catch(Exception unavailable){try{NetworkShareSelection.invalidateSaved(profile,expected);}catch(Exception ignored){}}
    EnvironmentSpecRuntime.requireIdentity(profile,expected);return result;
  }
  void operate(String id,String action,JSONObject candidate,String baseline){
    NativeNetwork n=NativeNetwork.get(profile);
    if(maintenanceStopped||!ProfileCatalog.get(profile).available(Profiles.slot(profile))){finish(id,false,"此环境已删除");return;}
    if("cancelPending".equals(action)){cancelPending(id,candidate);return;}
    if("measure".equals(action)){
      if("internal".equals(profile.getSharedPreferences("chat",0).getString("networkMode","external"))){
        n.measureLatency((ok,msg)->finish(id,ok,msg));
      }else{
        RequestBinding request=bindings.get(id);
        if(request==null){finish(id,false,"环境已变化，请重新测速");return;}
        io.execute(()->{
          try{finish(id,true,ExternalRouteProbe.measure(profile,request.identity));}
          catch(Exception unavailable){
            finish(id,false,unavailable instanceof ExternalRouteProbe.Unavailable?
                unavailable.getMessage():"当前线路测速未完成，请检查网络或代理后重试");
          }
        });
      }
      return;
    }
    if("selectEntry".equals(action)){
      if(!"internal".equals(profile.getSharedPreferences("chat",0).getString("networkMode","external"))){finish(id,false,"当前环境未使用内置订阅入口");return;}
      n.selectInteractive(candidate==null?"":candidate.optString("entry"),(ok,msg)->finish(id,ok,msg));
      return;
    }
    if("rescanEntries".equals(action)){
      if(!"internal".equals(profile.getSharedPreferences("chat",0).getString("networkMode","external"))){finish(id,false,"当前环境未使用内置订阅入口");return;}
      n.rescanInteractive((ok,msg)->finish(id,ok,msg));
      return;
    }
    if("rescanAndSelectFastest".equals(action)){
      if(!"internal".equals(profile.getSharedPreferences("chat",0).getString("networkMode","external"))){finish(id,false,"当前环境未使用内置订阅入口");return;}
      n.rescanAndSelectFastestInteractive((ok,msg)->finish(id,ok,msg));
      return;
    }
    boolean apply="apply".equals(action)||"external".equals(action);RequestBinding binding=bindings.get(id);boolean immediate=apply&&binding!=null&&NetworkApplyCoordinator.IMMEDIATE.equals(J.parse(binding.snapshot).optString("applicationPolicy"));
    if(leaseHeld()){if(apply)selectPolicy(id,action,candidate,baseline,NetworkApplyCoordinator.DEFER);else finish(id,false,ChromiumRouteLease.REASON);return;}
    if(busy(n)&&!immediate){if(apply)waitSaved(id,"等待回复和文件操作结束");else finish(id,false,"当前回复继续进行，网络配置可以先编辑保存");return;}
    if("verify".equals(action)){if(!n.ready){finish(id,false,"请先连接此窗口，再核验出口");return;}applying=true;activeApply=id;n.checkExit((ok,msg)->finish(id,ok,msg));return;}
    if("rescan".equals(action)){if(!"internal".equals(profile.getSharedPreferences("chat",0).getString("networkMode","external"))){finish(id,false,"当前窗口未使用内置订阅入口");return;}if(!n.ready){finish(id,false,"请先连接此窗口，再一键批量测速");return;}n.rescan((ok,msg)->finish(id,ok,msg));return;}
    if("reconnect".equals(action)){if("internal".equals(profile.getSharedPreferences("chat",0).getString("networkMode","external")))n.restart((ok,msg)->finish(id,ok,msg));else finish(id,ChromiumRuntime.refreshRoute(profile),"请在浏览器内查看系统线路的重新连接状态");return;}
    if("apply".equals(action)||"external".equals(action)){beginTransition(id,action,candidate,baseline);return;}
    finish(id,false,"未知网络操作");
  }
  /** Cancellation and confirmation share the main actor; storage work stays on IO. */
  void cancelPending(String id){cancelPending(id,null);}
  void cancelPending(String id,JSONObject candidate){
    final EnvironmentSpec.Identity expected;try{RequestBinding binding=bindings.get(id);expected=binding==null?ProfileCatalog.get(profile).identity(Profiles.slot(profile)):binding.identity;}catch(Exception invalid){finish(id,false,invalid.getMessage());return;}
    final boolean guarded=candidate!=null&&candidate.has("guardCandidateId");final String expectedCandidate=guarded?candidate.optString("guardCandidateId"):"";final long observedRevision=saveRevision;
    io.execute(()->{String error="",snapshot="";try{snapshot=EnvironmentSpecRuntime.withIntent(profile,()->{
      EnvironmentSpecRuntime.requireIdentity(profile,expected);JSONObject pending=NetworkChanges.pendingStrict(profile),marker=NetworkChanges.intent(pending);String current=marker==null?pending.length()==0?"":"legacy:"+NativeNetwork.hash(pending.toString()):marker.optString("id");
      if(guarded&&!expectedCandidate.equals(current))throw new java.io.IOException("待应用设置已变化，请重新打开后取消");return pending.toString();
    });}catch(Exception failure){error="待应用设置未能确认，当前配置保持不变";}
      final String failure=error,captured=snapshot;main.post(()->{if(!failure.isEmpty()){finish(id,false,failure);return;}if(observedRevision!=saveRevision){finish(id,false,"待应用设置已变化，请重新打开后取消");return;}cancelCaptured(id,expected,captured);});
    });
  }
  void cancelCaptured(String id,EnvironmentSpec.Identity expected,String snapshot){
    ++saveRevision;saving=false;retry.clear();main.removeCallbacks(pendingWake);Transition current=activeTransition;final Transition transition=current!=null&&snapshot.equals(current.expectedPendingSnapshot)?current:null;
    modelProof="";
    if(transition!=null&&!transition.confirmed){transition.cancelledByUser=true;transition.cancelled=true;}
    io.execute(()->{String error="";try{
      EnvironmentSpecRuntime.withIntent(profile,()->{EnvironmentSpecRuntime.requireIdentity(profile,expected);if(!snapshot.equals(NetworkChanges.pendingStrict(profile).toString()))throw new java.io.IOException("待应用设置已变化，请重新打开后取消");if(transition!=null&&transition.cancelledByUser){rollbackTransition(transition);if(transition.rollbackFailed)throw new java.io.IOException("原网络设置未能完整恢复，请重新编辑网络");}if(!EnvironmentSpecRuntime.cancelNetworkIntent(profile,expected,snapshot))throw new java.io.IOException("待应用设置已变化，请重新检查");return null;});
    }catch(Exception failure){error=failure.getMessage()==null?"待应用网络设置未能取消":failure.getMessage();}
      String failure=error;main.post(()->{if(transition!=null&&transition.cancelledByUser&&activeTransition==transition){transition.cancellationConfirmed=failure.isEmpty();deferTransition(transition);}finish(id,failure.isEmpty(),failure.isEmpty()?"待应用设置已取消，当前连接保持不变":failure);});
    });
  }
  void drainPending(){
    if(maintenanceStopped||drainReading||saving||applying||!choices.isEmpty())return;
    if(busy(NativeNetwork.peek()))return;
    drainReading=true;long revision=drainRevision;
    io.execute(()->{
      JSONObject readRow=new JSONObject(),readQueued=new JSONObject();EnvironmentSpec.Identity readIdentity=null;try{readRow=ProfileCatalog.get(profile).item(Profiles.slot(profile));if(readRow.optBoolean("created")){EnvironmentSpec.Identity identity=ProfileCatalog.get(profile).identity(Profiles.slot(profile));if(!identity.environmentId.equals(readRow.optString("environmentId"))||identity.generation!=readRow.optInt("generation"))throw new java.io.IOException("环境已变化");readIdentity=identity;EnvironmentSpecRuntime.Reconciled current=EnvironmentSpecRuntime.reconcileNetwork(profile,identity,modelProof);modelProof=current.proof;readQueued=current.pending;}}catch(Exception unavailable){/* No apply is admitted until the authoritative intent/model can be reconciled. Retry quietly. */}
      JSONObject row=readRow,queued=readQueued;EnvironmentSpec.Identity identity=readIdentity;
      main.post(()->{
        drainReading=false;if(revision!=drainRevision||identity==null||!row.optBoolean("created")||queued.length()==0||saving||applying)return;try{if(!NetworkApplyCoordinator.automatic(queued))return;}catch(Exception invalid){return;}if(!retry.due(new RequestBinding(identity,queued.toString()).key(),SystemClock.elapsedRealtime()))return;
        if(busy(NativeNetwork.peek()))return;
        String id="internal:"+UUID.randomUUID();
        if(!queued.optString("baseline").equals(NetworkChanges.hash(profile))){recoverPublished(id,identity,queued);return;}
        request(id,queued.optString("action"),queued.optJSONObject("config"),queued.optString("baseline"),true,identity.generation,queued.toString(),identity);
      });
    });
  }
  static final class Transition {
    ChromiumRouteLease.Handle routeChange;
    final String id,action,baseline;
    final JSONObject candidate;
    final EnvironmentSpec.Identity identity;
    final int generation;
    final long revision;
    String waitReason="等待网络与文件操作结束";
    String preparedProof="",expectedPendingSnapshot="",oldMode="external",oldEntry="",oldProxy="";
    boolean oldConfigured,oldVpn,fenced,confirmed,pendingReleased,rollbackFailed,cancellationConfirmed;
    volatile boolean cancelled,cancelledByUser;
    boolean rollbackComplete,immediate,originalRunning,rollbackAttempted;
    long originalRevision;
    NetworkApplicationReceipt savedReceipt;
    EnvironmentSpec.NetworkBinding originalNetwork;
    NetworkApplyCoordinator.RuntimeBinding runtimeBinding;
    String runtimeGeneration;
    byte[] oldExitBaseline;
    volatile String publishedHash="";
    NetworkSourceSelection.ActiveSnapshot transaction;
    Transition(String id,String action,JSONObject candidate,String baseline,EnvironmentSpec.Identity identity,long revision){
      this.identity=identity;this.id=id;this.action=action;this.candidate=J.parse(candidate.toString());
      this.baseline=baseline;this.generation=identity.generation;this.revision=revision;
    }
  }
  static final class DeferredTransition extends Exception {}
  void beginTransition(String id,String action,JSONObject candidate,String baseline){
    if(leaseHeld()){selectPolicy(id,action,candidate,baseline,NetworkApplyCoordinator.DEFER);return;}
    RequestBinding binding=bindings.get(id);if(binding==null){finish(id,false,"保存回执不可用，请重新检查配置");return;}Transition transition=new Transition(id,action,candidate,baseline,binding.identity,saveRevision);transition.expectedPendingSnapshot=binding.snapshot;transition.savedReceipt=binding.receipt;transition.immediate=NetworkApplyCoordinator.IMMEDIATE.equals(J.parse(binding.snapshot).optString("applicationPolicy"));applying=true;activeApply=id;activeTransition=transition;
    // Preparation never suppresses the real webpage's send observer or polling.
    io.execute(()->prepareTransition(transition));
  }
  static String proof(NetworkSourceSelection.Sources sources){return NetworkSourceSelection.payloadHash(sources.entryBytes)+":"+(sources.exitBytes==null?"manual":NetworkSourceSelection.payloadHash(sources.exitBytes));}
  void prepareTransition(Transition transition){
    try{
      if(transition.cancelled)throw new DeferredTransition();EnvironmentSpecRuntime.requireIdentity(profile,transition.identity);requireSavedRevision(transition);if(!transition.baseline.equals(NetworkChanges.hash(profile)))throw new java.io.IOException("此窗口配置已变化，请重新编辑");JSONObject pending=NetworkChanges.pendingStrict(profile);if(!transition.expectedPendingSnapshot.equals(pending.toString())||pending.length()==0||!transition.action.equals(pending.optString("action"))||!transition.baseline.equals(pending.optString("baseline"))||!transition.candidate.toString().equals(String.valueOf(pending.optJSONObject("config"))))throw new DeferredTransition();transition.expectedPendingSnapshot=pending.toString();
      if("apply".equals(transition.action))NetworkChanges.withSavedSources(profile,pending,sources->{transition.preparedProof=proof(sources);return null;});
      NativeNetwork original=NativeNetwork.peek();transition.runtimeGeneration=original==null?null:original.transport.call("snapshot","").optString("generation");transition.oldExitBaseline=new SecretStore(profile).get("exit-baseline");String mode=profile.getSharedPreferences("chat",0).getString("networkMode","external");JSONObject originalSettings=new SecretStore(profile).settings();
      transition.originalNetwork=EnvironmentSpecRuntime.binding(transition.identity,mode,originalSettings,profile.getSharedPreferences("chat",0).getString("proxy",""));NetworkCoreApplication originalProof=original==null?null:NetworkCoreApplication.observed(original);transition.originalRevision=originalProof==null?0:originalProof.savedRevision;
      transition.originalRunning="internal".equals(mode)&&original!=null&&original.verifiedRouteCurrent()&&original.connectionAdmission()==NetworkHealthPolicy.Admission.VERIFIED;
      if(!"apply".equals(transition.action))NetworkChanges.validate(profile,transition.action,transition.candidate);
      main.post(()->captureTransition(transition));
    }catch(Exception error){main.post(()->{if(error instanceof DeferredTransition)deferTransition(transition);else failTransition(transition,error);});}
  }
  void requireSavedRevision(Transition transition)throws Exception{
    EnvironmentSpec model=EnvironmentSpec.read(new SecretStore(profile).get(EnvironmentSpecRepository.STORE));
    if(transition.savedReceipt==null||!transition.identity.equals(model.identity)||transition.savedReceipt.savedRevision!=model.desiredRevision||!transition.savedReceipt.saved.equals(model.desired()))throw new DeferredTransition();
  }
  void requirePending(Transition transition)throws Exception{requireSavedRevision(transition);if(maintenanceStopped||transition.cancelled||transition.expectedPendingSnapshot.isEmpty()||!transition.expectedPendingSnapshot.equals(NetworkChanges.pendingStrict(profile).toString()))throw new DeferredTransition();EnvironmentSpecRuntime.requireIdentity(profile,transition.identity);if(!transition.baseline.equals(NetworkChanges.hash(profile)))throw new java.io.IOException("此窗口配置已变化，请重新编辑");}
  boolean owns(Transition transition){return !transition.cancelled&&activeTransition==transition&&transition.id.equals(activeApply)&&transition.revision==saveRevision;}
  boolean currentEnvironment(Transition transition){JSONObject row=ProfileCatalog.get(profile).item(Profiles.slot(profile));return row.optBoolean("created")&&!row.optBoolean("deleting")&&!row.optBoolean("resetting")&&row.optInt("generation")==transition.generation&&row.optString("environmentId").equals(transition.identity.environmentId);}
  boolean fenceIdle(Transition transition){
    if(leaseHeld()){transition.waitReason=ChromiumRouteLease.REASON;return false;}
    if(!owns(transition)||saving||!currentEnvironment(transition))return false;
    NativeNetwork network=NativeNetwork.get(profile);
    return !network.starting&&!network.measuringLatency;
  }
  void captureTransition(Transition transition){
    if(!fenceIdle(transition)){deferTransition(transition);return;}
    io.execute(()->commitTransition(transition));
  }
  /** The source/private leases wait only for this short main-thread state check, never HTTP or JS. */
  void commitGate(Transition transition)throws Exception{
    CountDownLatch gate=new CountDownLatch(1);java.util.concurrent.atomic.AtomicBoolean admitted=new java.util.concurrent.atomic.AtomicBoolean(),waiting=new java.util.concurrent.atomic.AtomicBoolean(true);
    main.post(()->{try{if(!waiting.get()||!fenceIdle(transition))return;if(transition.routeChange==null){transition.routeChange=tryLeaseChange();if(transition.routeChange==null){transition.waitReason=ChromiumRouteLease.REASON;return;}}transition.fenced=true;admitted.set(true);}finally{gate.countDown();}});
    if(!gate.await(3,TimeUnit.SECONDS)){waiting.set(false);throw new DeferredTransition();}waiting.set(false);if(!admitted.get())throw new DeferredTransition();
    if(transition.cancelled)throw new DeferredTransition();
  }
  void commitTransition(Transition transition){
    SharedPreferences preferences=profile.getSharedPreferences("chat",0);SecretStore vault=new SecretStore(profile);
    try{
      if(!transition.baseline.equals(NetworkChanges.hash(profile)))throw new java.io.IOException("此窗口配置已变化，请重新编辑");
      if("apply".equals(transition.action))NetworkChanges.withSavedSources(profile,J.parse(transition.expectedPendingSnapshot),sources->{
        if(!transition.preparedProof.equals(proof(sources)))throw new DeferredTransition();
        return NetworkSourceSelection.withActiveSnapshot(profile,()->{requirePending(transition);snapshotPreferences(transition,preferences);transition.transaction=new NetworkSourceSelection.ActiveSnapshot(vault);commitGate(transition);try{requirePending(transition);transition.transaction.write(sources,transition.candidate);if(!preferences.edit().putString("networkMode","internal").putBoolean("networkConfigured",true).putString("lastGoodEntry",transition.candidate.optString("entry").isEmpty()?transition.oldEntry:transition.candidate.optString("entry")).commit())throw new java.io.IOException("网络配置未能保存");transition.publishedHash=NetworkChanges.hash(profile);}catch(Exception failure){try{transition.transaction.rollback();restorePreferences(transition);}catch(Exception restoration){transition.rollbackFailed=true;failure.addSuppressed(restoration);}throw failure;}return null;});
      });
      else NetworkSourceSelection.withActiveSnapshot(profile,()->{requirePending(transition);snapshotPreferences(transition,preferences);commitGate(transition);try{requirePending(transition);if(!preferences.edit().putString("networkMode","external").putBoolean("networkConfigured",true).putString("proxy",transition.candidate.optString("proxy")).putBoolean("requireExternalVpn",transition.candidate.optBoolean("requireExternalVpn",true)).commit())throw new java.io.IOException("网络方式未能保存");transition.publishedHash=NetworkChanges.hash(profile);}catch(Exception failure){try{restorePreferences(transition);}catch(Exception restoration){transition.rollbackFailed=true;failure.addSuppressed(restoration);}throw failure;}return null;});
      main.post(()->completeTransition(transition));
    }catch(Exception error){rollbackTransition(transition);main.post(()->{if(error instanceof DeferredTransition)deferTransition(transition);else failTransition(transition,error);});}
  }
  void snapshotPreferences(Transition transition,SharedPreferences preferences){transition.oldMode=preferences.getString("networkMode","external");transition.oldEntry=preferences.getString("lastGoodEntry","");transition.oldConfigured=preferences.getBoolean("networkConfigured",false);transition.oldProxy=preferences.getString("proxy","");transition.oldVpn=preferences.getBoolean("requireExternalVpn",true);}
  void restorePreferences(Transition transition)throws Exception{if(transition.fenced&&!profile.getSharedPreferences("chat",0).edit().putString("networkMode",transition.oldMode).putBoolean("networkConfigured",transition.oldConfigured).putString("lastGoodEntry",transition.oldEntry).putString("proxy",transition.oldProxy).putBoolean("requireExternalVpn",transition.oldVpn).commit())throw new java.io.IOException("原网络设置未能完整恢复");}
  boolean publishedPreferencesCurrent(Transition transition){
    SharedPreferences p=profile.getSharedPreferences("chat",0);boolean internal="apply".equals(transition.action);
    return p.getString("networkMode","external").equals(internal?"internal":"external")&&p.getBoolean("networkConfigured",false)
      &&p.getString("proxy","").equals(internal?transition.oldProxy:transition.candidate.optString("proxy"))&&p.getBoolean("requireExternalVpn",true)==(internal?transition.oldVpn:transition.candidate.optBoolean("requireExternalVpn",true))
      &&p.getString("lastGoodEntry","").equals(internal&&!transition.candidate.optString("entry").isEmpty()?transition.candidate.optString("entry"):transition.oldEntry);
  }
  void restoreActiveSnapshot(Transition transition,boolean deletion)throws Exception{
    NetworkSourceSelection.withActiveSnapshot(profile,()->{
      String active=NetworkChanges.hash(profile);if(transition.publishedHash.isEmpty()?!active.equals(transition.baseline):!active.equals(transition.publishedHash)&&!active.equals(transition.baseline))throw new java.io.IOException("较新的线路已生效，旧操作未覆盖");
      if(deletion&&(transition.transaction==null||!transition.transaction.writing||transition.publishedHash.isEmpty()||!active.equals(transition.publishedHash)||!publishedPreferencesCurrent(transition)))throw new java.io.IOException("删除清理不再拥有原网络快照");
      if(transition.confirmed&&!transition.expectedPendingSnapshot.equals(NetworkChanges.pendingStrict(profile).toString()))throw new java.io.IOException("待应用配置已被更新，旧操作未恢复");
      if(transition.transaction!=null)transition.transaction.rollback();
      restorePreferences(transition);if(transition.fenced&&!deletion)restore(new SecretStore(profile),"exit-baseline",transition.oldExitBaseline);
      if(!transition.publishedHash.isEmpty())NetworkChanges.rebase(profile,NetworkChanges.lineage(transition.id,transition.publishedHash,transition.baseline,transition.generation));transition.rollbackComplete=true;return null;
    });
  }
  void rollbackTransition(Transition transition){
    if(transition.rollbackComplete)return;ProfileCatalog catalog=ProfileCatalog.get(profile);
    try{catalog.withIdentity(transition.identity,()->{restoreActiveSnapshot(transition,false);return null;});}
    catch(Exception unavailable){
      android.database.sqlite.SQLiteDatabase database=null;try{database=catalog.getWritableDatabase();database.beginTransaction();
        JSONObject row=catalog.item(transition.identity.slot);if(!NetworkApplyCoordinator.deletionCleanupOwner(transition.identity,row,transition.confirmed))throw unavailable;
        restoreActiveSnapshot(transition,true);database.setTransactionSuccessful();
      }catch(Exception denied){transition.rollbackFailed=true;}finally{if(database!=null)try{if(database.inTransaction())database.endTransaction();}catch(Exception cleanup){transition.rollbackFailed=true;}}
    }
  }
  void completeTransition(Transition transition){
    if(maintenanceStopped)return;
    if(!fenceIdle(transition)){io.execute(()->{rollbackTransition(transition);main.post(()->deferTransition(transition));});return;}
    confirmTransition(transition);
  }
  void confirmTransition(Transition transition){
    if(!fenceIdle(transition)){io.execute(()->{rollbackTransition(transition);main.post(()->deferTransition(transition));});return;}
    transition.confirmed=true;NativeNetwork network=NativeNetwork.get(profile);RequestBinding binding=bindings.get(transition.id);
    if(binding==null){finish(transition.id,false,"保存回执不可用");return;}
    io.execute(()->{String error="";NetworkApplyCoordinator.RuntimeBinding expected=null;try{
      expected=new NetworkApplyCoordinator.RuntimeBinding(transition.identity,binding.receipt.candidateId,binding.receipt.savedRevision,transition.expectedPendingSnapshot,transition.publishedHash,"apply".equals(transition.action)?NativeNetwork.transportFingerprint(transition.candidate):"",false,transition.runtimeGeneration);expected.requireCurrent(profile);
    }catch(Exception unavailable){error=unavailable.getMessage()==null?"网络操作结果尚未确认":unavailable.getMessage();}NetworkApplyCoordinator.RuntimeBinding runtime=expected;String failure=error;main.post(()->{
      if(!owns(transition)){finish(transition.id,false,"应用已由较新的配置替换");return;}if(!failure.isEmpty()){rollbackApplied(transition,failure);return;}
      transition.runtimeBinding=runtime;
      if("external".equals(transition.action))network.stopConfiguration(runtime,(ok,msg)->{transition.runtimeGeneration=network.transport.state.optString("generation");if(!owns(transition)){finish(transition.id,false,"应用已由较新的配置替换");return;}if(!ok){rollbackApplied(transition,msg);return;}binding.outcome=binding.receipt.unconfirmed("next-session","网络方式已保存，等待 Chromium 核验线路");finish(transition.id,true,"网络方式已保存，等待 Chromium 核验");io.execute(()->ChromiumRuntime.refreshRoute(profile));});
      else network.restartConfiguration(runtime,(ok,msg)->{transition.runtimeGeneration=network.transport.state.optString("generation");if(!owns(transition)){finish(transition.id,false,"应用已由较新的配置替换");return;}if(!ok){rollbackApplied(transition,msg);return;}confirmCoreApplication(transition,network);});
    });});
  }
  void confirmCoreApplication(Transition transition,NativeNetwork network){
    RequestBinding binding=bindings.get(transition.id);if(binding==null)return;
    io.execute(()->{NetworkCoreApplication proof=null;JSONObject outcome=null;String error="";try{
      transition.runtimeBinding.requireCurrent(profile);proof=NetworkCoreApplication.capture(transition.identity,binding.receipt.candidateId,binding.receipt.savedRevision,transition.publishedHash,network);
      outcome=EnvironmentSpecRuntime.recordNetworkApplication(profile,transition.runtimeBinding,proof);
      try{NetworkShareSelection.runningApplied(profile,proof);}catch(Exception unavailable){/* Sharing has its own typed unavailable result. */}
    }catch(Exception failure){error=failure.getMessage()==null?"网络操作结果尚未确认":failure.getMessage();}NetworkCoreApplication accepted=proof;JSONObject result=outcome;String failure=error;main.post(()->{
      if(!owns(transition)){finish(transition.id,false,"应用已由较新的配置替换");return;}
      if(!failure.isEmpty()||accepted==null||!accepted.current(network)){rollbackApplied(transition,failure.isEmpty()?"当前网络核验回执已变化":failure);return;}
      io.execute(()->{String cleanup="";try{transition.runtimeBinding.requireCurrent(profile);if(!accepted.current(network)||!NetworkChanges.clearIfCurrent(profile,transition.expectedPendingSnapshot))throw new java.io.IOException("待应用配置清理尚未确认");transition.pendingReleased=true;try{NetworkShareSelection.savedActive(profile,transition.identity,network.settings,new EnvironmentSpecRepository(profile).load());}catch(Exception unavailable){try{NetworkShareSelection.invalidateSaved(profile,transition.identity);}catch(Exception ignored){}}}catch(Exception unavailable){cleanup=unavailable.getMessage()==null?"应用记录尚未确认":unavailable.getMessage();}String pendingError=cleanup;main.post(()->{
        if(!owns(transition))return;if(!pendingError.isEmpty()){binding.outcome=binding.receipt.unconfirmed("core",pendingError);finish(transition.id,false,"网络已连接，应用记录待确认，请重试核验");return;}
        if(!accepted.current(network)){binding.outcome=binding.receipt.unconfirmed("core","连接在完成时发生变化");finish(transition.id,false,"连接状态已变化，请检查网络");return;}
        binding.outcome=result;finish(transition.id,true,"已应用");
      });});
    });});
  }
  void rollbackApplied(Transition transition,String cause){
    if(!owns(transition)||transition.rollbackAttempted)return;transition.rollbackAttempted=true;RequestBinding binding=bindings.get(transition.id);if(binding==null)return;
    io.execute(()->{String error="";NetworkApplyCoordinator.RuntimeBinding restored=null;boolean stale=false;try{
      NetworkApplyCoordinator.RuntimeBinding ownership=new NetworkApplyCoordinator.RuntimeBinding(transition.identity,binding.receipt.candidateId,binding.receipt.savedRevision,transition.expectedPendingSnapshot,transition.publishedHash,"apply".equals(transition.action)?NativeNetwork.transportFingerprint(transition.candidate):"",true);
      try{ownership.requireCurrent(profile);}catch(Exception changed){stale=true;throw changed;}
      rollbackTransition(transition);
      if(transition.rollbackFailed||!transition.rollbackComplete)throw new java.io.IOException("原线路配置恢复未完成");
      if(!transition.baseline.equals(NetworkChanges.hash(profile)))throw new java.io.IOException("原线路配置恢复待确认");
      restored=new NetworkApplyCoordinator.RuntimeBinding(transition.identity,binding.receipt.candidateId,binding.receipt.savedRevision,transition.expectedPendingSnapshot,transition.baseline,"internal".equals(transition.oldMode)?NativeNetwork.transportFingerprint(new SecretStore(profile).settings()):"",true,transition.runtimeGeneration);
      restored.requireCurrent(profile);
    }catch(Exception failure){error=failure.getMessage()==null?"网络操作结果尚未确认":failure.getMessage();}NetworkApplyCoordinator.RuntimeBinding runtime=restored;String failure=error;boolean superseded=stale;main.post(()->{
      if(!owns(transition))return;
      if(superseded){binding.outcome=binding.receipt.unconfirmed("core","配置或会话已变化，旧应用结果未确认");finish(transition.id,false,"配置或会话已变化，旧应用结果未确认");return;}
      if(!failure.isEmpty()){finishRollback(transition,"unconfirmed","应用失败，原线路恢复待确认");return;}
      if(!transition.originalRunning){NativeNetwork.get(profile).stopConfiguration(runtime,(ok,message)->{if(owns(transition))finishRollback(transition,ok?"stopped":"unconfirmed",ok?"应用失败，原配置已保留，当前未连接":"应用失败，原线路恢复待确认");});return;}
      NativeNetwork network=NativeNetwork.get(profile);
      network.restartConfiguration(runtime,(ok,message)->{
        if(!owns(transition))return;if(!ok){finishRollback(transition,"unconfirmed","应用失败，原线路恢复待确认");return;}
        io.execute(()->{NetworkCoreApplication proof=null;try{runtime.requireCurrent(profile);proof=NetworkCoreApplication.captureRollback(transition.identity,transition.originalRevision,transition.baseline,network);if(!NetworkApplicationReceipt.sameNetwork(transition.originalNetwork,proof.network))proof=null;else try{NetworkShareSelection.runningApplied(profile,proof);}catch(Exception unavailable){}}catch(Exception ignored){}NetworkCoreApplication original=proof;main.post(()->{
          if(!owns(transition))return;boolean verified=original!=null&&original.current(network);finishRollback(transition,verified?"verified":"unconfirmed",verified?"应用失败，仍使用原线路":"应用失败，原线路恢复待确认");
        });});
      });
    });});
  }
  void finishRollback(Transition transition,String state,String message){
    RequestBinding binding=bindings.get(transition.id);if(binding==null)return;
    io.execute(()->{String next="";try{next=EnvironmentSpecRuntime.selectNetworkApplicationPolicy(profile,binding.identity,transition.expectedPendingSnapshot,binding.receipt.candidateId,NetworkApplyCoordinator.FAILED);}catch(Exception ignored){}String snapshot=next;main.post(()->{
      if(!owns(transition))return;if(!snapshot.isEmpty())transition.expectedPendingSnapshot=snapshot;
      binding.outcome=binding.receipt.applicationFailed(state,message);finish(transition.id,false,message);
    });});
  }
  void deferTransition(Transition transition){
    if(activeTransition!=transition)return;if(transition.rollbackFailed){failTransition(transition,new java.io.IOException("网络设置恢复未完成，请重试应用"));return;}
    RequestBinding binding=bindings.get(transition.id);
    if(leaseHeld()&&!transition.cancelledByUser&&!transition.confirmed&&!transition.fenced){transition.cancelled=true;applying=false;activeApply="";activeTransition=null;if(transition.routeChange!=null){transition.routeChange.close();transition.routeChange=null;}selectPolicy(transition.id,transition.action,transition.candidate,transition.baseline,NetworkApplyCoordinator.DEFER);return;}
    if(!transition.cancelledByUser&&transition.immediate){failTransition(transition,new java.io.IOException("当前任务或网页状态已变化，请重试应用"));return;}
    transition.cancelled=true;if(!transition.cancelledByUser){long now=SystemClock.elapsedRealtime();retry.defer(transition.identity.environmentId+":"+transition.identity.generation+":"+NativeNetwork.hash(transition.expectedPendingSnapshot),transition.waitReason,now);if(retry.failures<5&&!leaseHeld())main.postDelayed(pendingWake,Math.max(1,retry.nextAttempt-now));}
    finish(transition.id,true,transition.cancelledByUser?transition.cancellationConfirmed?"待应用设置已取消，当前连接保持不变":"取消结果尚未确认，请重新检查待应用设置":"网络设置已保存，"+transition.waitReason+"后自动应用");
  }
  void failTransition(Transition transition,Exception error){
    if(activeTransition!=transition)return;
    String message=error.getMessage()==null?"应用失败，当前线路未改变":error.getMessage();RequestBinding binding=bindings.get(transition.id);
    if(binding==null){transition.cancelled=true;finish(transition.id,false,message);return;}
    io.execute(()->{NetworkCoreApplication retained=null;try{NativeNetwork network=NativeNetwork.peek();if(!transition.rollbackFailed&&network!=null&&transition.baseline.equals(NetworkChanges.hash(profile))&&"internal".equals(profile.getSharedPreferences("chat",0).getString("networkMode","external")))retained=NetworkCoreApplication.captureRollback(transition.identity,transition.originalRevision,transition.baseline,network);}catch(Exception unavailable){}try{EnvironmentSpecRuntime.selectNetworkApplicationPolicy(profile,binding.identity,transition.expectedPendingSnapshot,binding.receipt.candidateId,NetworkApplyCoordinator.FAILED);}catch(Exception ignored){}NetworkCoreApplication original=retained;main.post(()->{if(activeTransition!=transition)return;boolean verified=original!=null&&original.current(NativeNetwork.peek());String text=verified?"应用失败，仍使用原线路":message;binding.outcome=!currentEnvironment(transition)?binding.receipt.pending(message):binding.receipt.applicationFailed(verified?"verified":transition.rollbackFailed?"unconfirmed":"unchanged",text);transition.cancelled=true;finish(transition.id,false,text);});});
  }
  private static void fillInternalLatency(Bundle result,NativeNetwork n,boolean refresh,Context profile){
    if(refresh)n.refreshLatency(true);
    long now=System.currentTimeMillis();
    JSONObject settings=n.settings==null?new JSONObject():n.settings;
    boolean entryOnly=NativeNetwork.entryOnlyExit(settings);
    result.putBoolean("entryOnly",entryOnly);
    String exitNode=entryOnly?"":(NativeNetwork.subscribedExit(settings)?settings.optString("exitNodeName"):settings.optString("exitName"));
    if(exitNode.startsWith("Exit|"))exitNode=exitNode.substring(5);
    exitNode=exitNode==null?"":exitNode.trim();
    result.putString("exitNode",exitNode);
    String exitIp=n.exitIp==null?"":n.exitIp.trim();
    String exitRegion=NetworkRegion.region(profile,exitIp);
    String exitCode=NetworkRegion.countryCode(profile,exitIp);
    if(exitCode.isEmpty()&&!exitIp.isEmpty()&&n.proxyPort>0){
      NetworkRegion.lookupAsync(profile,exitIp,new java.net.Proxy(java.net.Proxy.Type.HTTP,new java.net.InetSocketAddress("127.0.0.1",n.proxyPort)),null);
    }
    if(exitCode.isEmpty()){
      String declared=entryOnly?"":settings.optString("exitRegion","");
      String hint=entryOnly?NetworkCountryHint.code(n.currentEntry):NetworkCountryHint.code(exitNode,declared);
      if(!hint.isEmpty()){
        exitCode=hint;
        if(exitRegion.isEmpty())exitRegion=NodeRegion.country(hint);
      }else if(exitRegion.isEmpty()){
        exitRegion=declared.trim();
      }
    }
    result.putString("exitRegion",exitRegion);
    result.putString("exitCountryCode",exitCode);
    JSONObject reading=n.latencyReading;
    boolean current=WindowNetworkState.matchesLatencyReading(n,reading);
    JSONObject sample=current?reading:n.quality.currentSample(n.currentEntry,now,n.probeRouteKey());
    result.putInt("delay",sample.optInt("delay",-1));
    result.putLong("delayAt",sample.optLong("at",0L));
    result.putString("delayKind",sample.optString("kind","unknown"));
    result.putBoolean("delayCurrent",current||sample.optLong("measurement",0L)>0);
    result.putBoolean("measuring",n.measuringLatency||n.latencyRefreshQueued);
    result.putLong("remaining",n.latencyRemaining(now));
  }
  static void restore(SecretStore store,String slot,byte[] value)throws Exception{if(value==null)store.remove(slot);else store.put(slot,value);}
  @Override public Cursor query(Uri u,String[] p,String s,String[] a,String o){return null;}@Override public String getType(Uri u){return null;}@Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}@Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}@Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
}
