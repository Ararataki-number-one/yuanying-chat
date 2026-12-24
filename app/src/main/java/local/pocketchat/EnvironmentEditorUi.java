package local.pocketchat;

import android.app.*;
import android.content.Context;
import android.graphics.*;
import java.io.IOException;
import android.text.*;
import android.widget.*;
import org.json.*;
import java.util.*;

/** One editor owns profile identity, browser policy and preferences. Network connects separately. */
final class EnvironmentEditorUi {
  static final int BASIC=0, NETWORK=1, BROWSER=2, PREFERENCES=3;
  static final String[] SECTIONS={"基本信息","网络配置","指纹浏览","使用偏好"};

  static JSONObject current(MainActivity a){
    JSONObject values=AppPrefs.values(a),meta=ProfileCatalog.get(a).item(Profiles.slot(a));
    try{
      values.put("name",meta.optString("name"));values.put("group",meta.optString("group"));values.put("notes",meta.optString("notes"));values.put("desktopSite",meta.optBoolean("desktopSite"));
    }catch(JSONException ignored){}
    return values;
  }
  static void returnToList(MainActivity a){if(a.getIntent().getBooleanExtra("returnToEnvironmentList",false)){a.getIntent().removeExtra("returnToEnvironmentList");a.startActivity(new android.content.Intent(a,WindowHomeActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK|android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));}}
  static void show(MainActivity a){editTab(a,BASIC);}
  static void editTab(MainActivity a,int tab){
    EnvironmentSpec.Identity expected=editorIdentity(a);
    if(expected==null){unavailable(a);returnToList(a);return;}
    ProfileCatalog catalog=ProfileCatalog.get(a);
    JSONObject draft=J.parse(catalog.item(expected.slot).optString("draft"));
    if(draft.length()>0){
      EnvironmentEditorCompose.choose(a,"有未应用的环境草稿","继续草稿","编辑已保存配置",
          ()->edit(a,draft,tab,expected,true),()->edit(a,current(a),tab,expected,false),()->returnToList(a),false);
    }else edit(a,current(a),tab,expected,false);
  }
  static void edit(MainActivity a,JSONObject value){edit(a,value,BASIC,editorIdentity(a),false);}
  static void edit(MainActivity a,JSONObject initial,int tab,EnvironmentSpec.Identity identity){edit(a,initial,tab,identity,false);}

  static void edit(MainActivity a,JSONObject initial,int tab,EnvironmentSpec.Identity identity,boolean fromDraft){
    // Old drafts may lack newly introduced metadata; inherit its current value.
    if(!editorCurrent(a,identity)){unavailable(a);returnToList(a);return;}
    JSONObject existing=current(a);
    final boolean[] saving={false},dialogClosed={false};
    final EnvironmentFingerprintFormUi.State fpState=EnvironmentFingerprintFormUi.State.createDefault(existing.optBoolean("desktopSite"));
    final String legacyPlaintextCookies=fromDraft?initial.optString("cookiesText","").trim():"";
    fpState.cookiesText=legacyPlaintextCookies;
    final ChromiumFingerprintStore.State[] fpLoaded={null};
    final String[] fpBaselineSpec={""};
    final String[] initialCookiesRef={legacyPlaintextCookies};
    JSONObject fields=J.parse(existing.toString());
    for(Iterator<String> keys=initial.keys();keys.hasNext();){
      String key=keys.next();
      if(!"cookiesText".equals(key))try{fields.put(key,initial.opt(key));}catch(JSONException ignored){}
    }
    EnvironmentEditorCompose dialog=new EnvironmentEditorCompose(a,fpState,fields,null,tab);
    Runnable[] loadFingerprint={null};
    loadFingerprint[0]=()->new Thread(()->{
      ChromiumFingerprintStore.State loaded=null;
      String loadedDraftCookies="";
      String loadedDraftSeed="";
      String err="";
      try{
        Context envCtx=Profiles.context(a,identity.slot);
        loaded=ChromiumFingerprintStore.load(envCtx);
        if(fromDraft){
          loadedDraftCookies=EnvironmentBundleManager.loadEditorDraftCookies(envCtx);
          loadedDraftSeed=EnvironmentBundleManager.loadEditorDraftSeed(envCtx);
          // Migrate any legacy plaintext cookiesText out of SQLite into encrypted SecretStore.
          if(initial.has("cookiesText")){
            try{
              if(loadedDraftCookies.isEmpty()&&!legacyPlaintextCookies.isEmpty()){
                EnvironmentBundleManager.saveEditorDraftSecrets(envCtx,legacyPlaintextCookies,loadedDraftSeed);
                loadedDraftCookies=legacyPlaintextCookies;
              }
              ProfileCatalog catalog=ProfileCatalog.get(a);
              catalog.withIdentity(identity,()->{
                JSONObject curDraft=J.parse(catalog.item(identity.slot).optString("draft"));
                if(curDraft.has("cookiesText")){
                  curDraft.remove("cookiesText");
                  catalog.draft(identity.slot,curDraft);
                }
                return null;
              });
            }catch(Exception ignored){}
          }
        }
      }catch(Exception ex){
        err=ex.getMessage()==null?"读取指纹配置失败":ex.getMessage();
      }
      ChromiumFingerprintStore.State res=loaded;
      String draftCookies=loadedDraftCookies;
      String draftSeed=loadedDraftSeed;
      String fail=err;
      a.handler.post(()->{
        if(a.isDestroyed()||a.isFinishing()||dialogClosed[0])return;
        if(!editorCurrent(a,identity)){unavailable(a);dialog.dismiss();return;}
        if(res==null||!fail.isEmpty()){dialog.fail(fail.isEmpty()?"读取失败":fail);return;}
        if(fromDraft&&!draftCookies.isEmpty()){
          fpState.cookiesText=draftCookies;
          initialCookiesRef[0]=draftCookies;
        }
        fpLoaded[0]=res;
        ChromiumFingerprintSpec diskSpec=ChromiumFingerprintSpec.from(res.spec());
        fpBaselineSpec[0]=diskSpec.json().toString();
        fpState.applyLoaded(diskSpec,res.seed);
        JSONObject draftFp=fromDraft?initial.optJSONObject("fingerprintSpec"):null;
        if(draftFp!=null){
          try{
            fpState.applyLoaded(ChromiumFingerprintSpec.from(draftFp),res.seed);
          }catch(Exception ignored){}
        }
        if(fromDraft&&!draftSeed.isEmpty()&&!draftSeed.equals(res.seed)){
          fpState.seed=draftSeed;
          fpState.seedRotated=true;
        }
        dialog.loaded();
      });
    },"env-editor-fp-load").start();
    loadFingerprint[0].run();

    java.util.function.Supplier<JSONObject> read=()->{
      JSONObject value=dialog.metadata();
      try{
        String ck=fpState.cookiesText==null?"":fpState.cookiesText.trim();
        value.put("hasCookieDraft",!ck.isEmpty());
        value.put("hasSeedDraft",fpState.seedRotated);
        if(fpLoaded[0]!=null)value.put("fingerprintSpec",fpState.toSpecJson());
      }catch(Exception ignored){}
      return value;
    };
    final JSONObject baseline=read.get();
    Runnable exit=()->{
      if(saving[0]){a.status("正在保存环境，请稍候");return;}
      JSONObject value=read.get();boolean dirty=false;java.util.Iterator<String> keys=value.keys();while(keys.hasNext()){String key=keys.next();if("fingerprintSpec".equals(key)||"cookiesText".equals(key)||"hasCookieDraft".equals(key)||"hasSeedDraft".equals(key))continue;if(!java.util.Objects.equals(value.opt(key),baseline.opt(key))){dirty=true;break;}}
      if(!dirty&&fpLoaded[0]!=null){
        try{
          if(!fpState.toSpecJson().toString().equals(fpBaselineSpec[0])||fpState.seedRotated)dirty=true;
        }catch(Exception ignored){}
      }
      String curCookies=fpState.cookiesText==null?"":fpState.cookiesText.trim();
      if(!dirty&&!curCookies.equals(initialCookiesRef[0]))dirty=true;
      if(!dirty){dialog.dismiss();return;}
      EnvironmentEditorCompose.choose(a,"退出前保留修改？","存草稿并退出","放弃本次修改",
          ()->{if(saveDraftWithSecrets(a,identity,value,fpState))dialog.dismiss();},dialog::dismiss,null,true);
    };
    Runnable network=()->{
      if(!saveDraftWithSecrets(a,identity,read.get(),fpState))return;
      a.getIntent().removeExtra("returnToEnvironmentList");dialog.dismiss();a.status("编辑内容已保存为草稿");a.hub.networkFor(identity.slot);a.hub.networkWorkspace.openEditor(identity.slot,false);
    };
    Runnable draft=()->{
      if(saveDraftWithSecrets(a,identity,read.get(),fpState)){dialog.dismiss();a.status("环境草稿已保存，尚未应用");}
    };
    Runnable save=()->{
      if(saving[0])return;
      saving[0]=true;
      final String cookiesRaw=fpState.cookiesText.trim();
      JSONObject value=read.get();
      java.util.function.Consumer<Boolean> done=ok->{
        saving[0]=false;
        if(a.isDestroyed())return;
        if(ok)dialog.dismiss();else dialog.fail("配置未能保存，请核对填写内容后重试。");
      };
      if(!applyNative(a,identity,value,null)){done.accept(false);return;}
      final ChromiumFingerprintStore.State loadedRef=fpLoaded[0];
      boolean fpDirty=false;
      JSONObject desiredFp=null;
      if(loadedRef!=null){
        try{
          desiredFp=fpState.toSpecJson();
          fpDirty=!desiredFp.toString().equals(fpBaselineSpec[0])||fpState.seedRotated;
        }catch(Exception invalid){
          saving[0]=false;dialog.fail("指纹配置无效，请检查后重试。");
          return;
        }
      }
      if(!fpDirty&&cookiesRaw.isEmpty()){
        clearDraftAfterSave(a,identity);
        done.accept(true);
        return;
      }
      final boolean saveFp=fpDirty;
      final JSONObject fpPayload=desiredFp;
      final String nextSeed=fpState.seedRotated?fpState.seed:null;
      new Thread(()->{
        int stagedCookies=0;
        String err="";
        try{
          Context envCtx=Profiles.context(a,identity.slot);
          if(saveFp&&loadedRef!=null&&fpPayload!=null){
            ChromiumFingerprintStore.saveWithSeed(envCtx,identity,loadedRef.revision,fpPayload,nextSeed);
          }
          if(!cookiesRaw.isEmpty()){
            stagedCookies=EnvironmentFingerprintFormUi.stageCookiesIfPresent(envCtx,identity,cookiesRaw);
          }
          EnvironmentBundleManager.clearEditorDraftSecrets(envCtx);
          try{ProfileCatalog.get(a).withIdentity(identity,()->{ProfileCatalog.get(a).draft(identity.slot,null);return null;});}catch(Exception ignored){}
        }catch(Exception ex){
          err=ex.getMessage()==null?"指纹或 Cookie 保存失败，请重试":ex.getMessage();
        }
        final int finalCookies=stagedCookies;
        final String failMsg=err;
        a.handler.post(()->{
          if(a.isDestroyed())return;
          if(!failMsg.isEmpty()){
            saving[0]=false;dialog.fail(failMsg);
            return;
          }
          if(a.hub!=null)a.hub.refresh();
          if(saveFp&&finalCookies>0)a.status("环境与指纹配置已保存，已预置 "+finalCookies+" 条 Cookie");
          else if(saveFp)a.status("环境与指纹配置已保存（返回网页自动生效）");
          else if(finalCookies>0)a.status("环境配置已保存，已预置 "+finalCookies+" 条 Cookie");
          done.accept(true);
        });
      },"env-editor-fp-save").start();
    };
    dialog.show(exit,draft,network,loadFingerprint[0],save,()->{dialogClosed[0]=true;returnToList(a);});
  }

  static boolean saveDraftWithSecrets(MainActivity a,EnvironmentSpec.Identity identity,JSONObject value,
                                      EnvironmentFingerprintFormUi.State fpState){
    if(!editorCurrent(a,identity)){unavailable(a);return false;}
    try{
      Context envCtx=Profiles.context(a,identity.slot);
      String cookies=fpState!=null&&fpState.cookiesText!=null?fpState.cookiesText.trim():"";
      String rotatedSeed=(fpState!=null&&fpState.seedRotated)?fpState.seed:"";
      EnvironmentBundleManager.saveEditorDraftSecrets(envCtx,cookies,rotatedSeed);
    }catch(Exception secretFail){
      PocketGlasmioDialogs.info(a,"环境草稿","加密草稿存储失败，请重试，未保存明文 Cookie。");
      return false;
    }
    return saveDraft(a,identity,value);
  }
  static void clearDraftAfterSave(MainActivity a,EnvironmentSpec.Identity identity){
    if(identity==null)return;
    final Context appCtx=a.getApplicationContext();
    new Thread(()->{
      EnvironmentBundleManager.clearEditorDraftSecrets(Profiles.context(appCtx,identity.slot));
      try{ProfileCatalog.get(appCtx).withIdentity(identity,()->{ProfileCatalog.get(appCtx).draft(identity.slot,null);return null;});}catch(Exception ignored){}
    },"env-editor-draft-clear").start();
  }
  static boolean saveDraft(MainActivity a,EnvironmentSpec.Identity identity,JSONObject value){
    if(a.isDestroyed()||a.isFinishing())return false;
    ProfileCatalog catalog=ProfileCatalog.get(a);
    try{
      catalog.withIdentity(identity,()->{
        // Preserve values from older drafts while updating fields this editor supports.
        // Never persist plaintext cookiesText into SQLite.
        JSONObject draft=J.parse(catalog.item(identity.slot).optString("draft"));
        draft.remove("cookiesText");
        for(Iterator<String> keys=value.keys();keys.hasNext();){
          String key=keys.next();
          if("cookiesText".equals(key))continue;
          draft.put(key,value.get(key));
        }
        catalog.draft(identity.slot,draft);return null;
      });
      return true;
    }catch(Exception changed){PocketGlasmioDialogs.info(a,"环境草稿","环境已变化或草稿暂时无法保存，请重新打开环境后重试。");return false;}
  }
  static boolean validMetadata(MainActivity a,JSONObject value,EditText name){
    String title=value.optString("name").trim();
    if(title.isEmpty()||title.length()>24){a.status("请输入 1–24 字名称");return false;}
    if(value.optString("group").length()>12||value.optString("notes").length()>120){a.status("分组最多 12 字，备注最多 120 字");return false;}
    return true;
  }
  static EnvironmentSpec.Identity editorIdentity(MainActivity a){
    if(a.isDestroyed()||a.isFinishing())return null;
    try{return ProfileCatalog.get(a).identity(Profiles.slot(a));}
    catch(Exception unavailable){return null;}
  }
  static boolean editorCurrent(MainActivity a,EnvironmentSpec.Identity expected){
    return expected!=null&&expected.equals(editorIdentity(a));
  }
  static void unavailable(MainActivity a){a.status("环境已变化或暂不可用。请重新打开环境编辑。");}
  // Preference memory can change before disk confirmation, and SQLite commits separately.
  static void saveFailed(MainActivity a){a.status("配置未能确认保存。填写内容仍保留，请重试。");}

  static boolean applyNative(MainActivity a,EnvironmentSpec.Identity identity,JSONObject value,EditText name){
    if(!editorCurrent(a,identity)){unavailable(a);return false;}
    if(!validMetadata(a,value,name))return false;
    ProfileCatalog catalog=ProfileCatalog.get(a);
    try{
      catalog.withIdentity(identity,()->{
        catalog.details(identity.slot,value.optString("group"),value.optString("notes"));
        if(!AppPrefs.apply(Profiles.context(a,identity.slot),value))throw new IOException("Environment preferences not committed");
        Profiles.rename(a,identity.slot,value.optString("name"));
        return null;
      });
    }catch(Exception changed){saveFailed(a);return false;}
    if(a.hub!=null)a.hub.refresh();
    a.status("环境配置已保存");return true;
  }
  static void storage(MainActivity a){
    ProfileCatalog catalog=ProfileCatalog.get(a);
    EnvironmentSpec.Identity identity=editorIdentity(a);
    if(identity==null)return;
    JSONObject scan=AppPrefs.temporaryCache(a,System.currentTimeMillis(),false);
    PocketGlasmioDialogs.alert(a,"数据与存储",DefaultDownloads.description(a)+"\n超过 30 天的旧临时文件 · "
        +DownloadTasks.amount(scan.optLong("bytes"))+"，保留任务引用的 "+scan.optInt("protected")+" 个文件。","清理旧临时文件",true,()->{
      if(!editorCurrent(a,identity))return;
      try{
        JSONObject result=catalog.withIdentity(identity,()->AppPrefs.temporaryCache(a,System.currentTimeMillis(),true));
        a.status("已清理 "+result.optInt("removed")+" 个旧临时文件");
      }catch(Exception changed){PocketGlasmioDialogs.info(a,"数据与存储","环境已变化或暂时无法清理，请重新打开后重试。");}
    });
  }
}
