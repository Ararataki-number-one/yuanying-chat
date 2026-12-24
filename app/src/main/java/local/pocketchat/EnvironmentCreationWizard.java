package local.pocketchat;

import android.content.Context;
import org.json.JSONObject;

/** Creation controller for the segmented editor and final confirmation. */
final class EnvironmentCreationWizard {
  final WindowHomeActivity a;
  final int id,generation;
  EnvironmentEditorCompose dialog;
  final EnvironmentFingerprintFormUi.State fpState;
  final String initialFpDigest;
  boolean confirmingExit;
  int sourceType,sourceSlot;
  String title,group="",notes="",homeUrl=BrowserPreferences.DEFAULT_URL;
  boolean makeDefault;
  EnvironmentSpec.Identity shownNetworkSource;

  EnvironmentCreationWizard(WindowHomeActivity activity,int id,int generation){
    this.a=activity;
    this.id=id;this.generation=generation;title="环境 "+(id+1);sourceSlot=AppSettings.defaultSlot(a);
    this.fpState=EnvironmentFingerprintFormUi.State.createDefault(true);
    this.initialFpDigest=fpState.digest();
  }

  void show(){dialog=EnvironmentEditorCompose.create(this);}

  void close(){
    boolean dirty=!title.equals("环境 "+(id+1))||!group.isEmpty()||!notes.isEmpty()
        ||sourceType!=0||makeDefault||!BrowserPreferences.DEFAULT_URL.equals(homeUrl)
        ||!fpState.digest().equals(initialFpDigest);
    if(!dirty){dialog.dismiss();return;}
    if(confirmingExit)return;
    confirmingExit=true;
    HomeManagementSheets.confirmExit(a,()->confirmingExit=false,dialog::dismiss);
  }

  void create(){
    if(a.preparing)return;
    boolean clone=sourceType!=2;
    EnvironmentSpec.Identity networkSource=shownNetworkSource;
    if(clone&&(networkSource==null||!networkSource.equals(WindowHomeActivity.selectionIdentity(ProfileCatalog.get(a).item(networkSource.slot))))){
      PocketGlasmioDialogs.info(a,"来源环境暂不可用","请重新选择来源环境，或使用自己配置网络。");
      return;
    }
    final JSONObject fpSpecJson;
    try{
      fpSpecJson=fpState.toSpecJson();
    }catch(Exception invalid){
      PocketGlasmioDialogs.info(a,"指纹配置无效","请检查指纹设置后重试。");
      return;
    }
    a.showProblem("");a.preparing=true;a.invalidateScreen();
    Context source=clone?Profiles.context(a,networkSource.slot):Profiles.global(a);dialog.dismiss();
    final boolean desktopSetting=fpState.desktop,setDefault=makeDefault;
    final String proposedTitle=title,proposedGroup=group,proposedNotes=notes,proposedHome=homeUrl;
    final String fpSeed=fpState.seed,proposedCookies=fpState.cookiesText==null?"":fpState.cookiesText.trim();
    new Thread(()->{
      EnvironmentSpec.Identity created=null;
      String error="";
      String postWarn="";
      try{
        created=Profiles.create(source,id,generation,networkSource,proposedTitle,proposedGroup,desktopSetting,setDefault,proposedHome);
        if(created!=null){
          Context dest=Profiles.context(a,created.slot);
          if(!proposedNotes.isEmpty()){
            try{ProfileCatalog.get(a).details(created.slot,proposedGroup,proposedNotes);}catch(Exception ignored){}
          }
          try{
            ChromiumFingerprintStore.initializeCopy(dest,created,fpSpecJson,fpSeed);
            if(!proposedCookies.isEmpty()){
              EnvironmentFingerprintFormUi.stageCookiesIfPresent(dest,created,proposedCookies);
            }
          }catch(Exception postFailure){
            postWarn=postFailure.getMessage()==null?"环境已创建，但指纹或 Cookie 初始化失败，可在编辑页重新保存":postFailure.getMessage();
          }
        }
      }catch(Exception failure){
        error=failure.getMessage()==null?"环境准备失败，请重试":failure.getMessage();
      }
      EnvironmentSpec.Identity result=created;
      String issue=error;
      String warning=postWarn;
      a.handler.post(()->{
        a.preparing=false;
        if(a.isFinishing()||a.isDestroyed())return;
        a.invalidateScreen();
        a.refresh();
        if(result==null){a.showProblem(issue);return;}
        if(!warning.isEmpty())a.showProblem(warning);
        JSONObject current=ProfileCatalog.get(a).item(result.slot);
        if(!result.equals(WindowHomeActivity.selectionIdentity(current))){a.showProblem("环境已变化，请刷新后重新选择");return;}
        a.openExpected(current,clone?"chat":"network",clone);
      });
    },"window-create").start();
  }
}
