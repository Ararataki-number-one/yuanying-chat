package local.pocketchat;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** User-initiated system document picker for portable environment settings. */
public final class EnvironmentConfigBackupActivity extends ThemedActivity {
  static final int EXPORT=841,IMPORT=842;
  static final String EXTRA_BUNDLE_SLOT="pcenvSlot";
  static final String EXTRA_BUNDLE_HAS_COOKIES="pcenvHasCookies";
  static final String EXPORT_COOKIES_SLOT="bundle-export-cookies";
  private static final String IMPORT_PICKER_PENDING="environmentConfigImportPending";
  private static final String EXPORT_PICKER_PENDING="environmentConfigExportPending";
  private static final String EXPORT_CIPHERTEXT="environmentConfigExportCiphertext";
  final ExecutorService worker=Executors.newSingleThreadExecutor();
  volatile long owner=1;boolean busy;int picker;byte[] pending;
  byte[] pendingExport;
  boolean pendingExportIsPcenv;
  boolean pendingExportIsLpenv;
  private BackupComposeScreen screen;
  private Runnable pendingSheet;
  private boolean directExportPending;
  @Override public void onCreate(Bundle state){
    super.onCreate(state);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    if(state!=null&&state.getBoolean(EXPORT_PICKER_PENDING)){
      picker=EXPORT;
      byte[] encrypted=state.getByteArray(EXPORT_CIPHERTEXT);
      if(validExport(encrypted)){
        pendingExport=encrypted.clone();
        pendingExportIsLpenv=AgeV1Codec.isAgeV1File(encrypted);
        pendingExportIsPcenv=!pendingExportIsLpenv&&EnvironmentBundleCodec.isPcenvFile(encrypted);
      }
    }else if(state!=null&&state.getBoolean(IMPORT_PICKER_PENDING))picker=IMPORT;
    screen=new BackupComposeScreen(this);
    setContentView(screen.view());
    if(picker==EXPORT)message("请选择备份保存位置");
    int directSlot=getIntent()==null?-1:getIntent().getIntExtra(EXTRA_BUNDLE_SLOT,-1);
    boolean hasCookies=getIntent()!=null&&getIntent().getBooleanExtra(EXTRA_BUNDLE_HAS_COOKIES,false);
    if((state==null||state.getBoolean("directExportPending"))&&directSlot>=0&&directSlot<Profiles.MAX){
      directExportPending=true;
      whenUnlocked(()->{
        directExportPending=false;
        openPcenvExportOptions(directSlot,hasCookies);
      });
    }
  }

  // The picker and password flows own at most one pending operation. Keep
  // decrypted previews in this Activity only, never in saved instance state.
  private void whenUnlocked(Runnable sheet){
    pendingSheet=sheet;
    presentPendingSheet();
  }
  private void presentPendingSheet(){
    if(pendingSheet==null||!AppLockManager.canPresentSheet(this))return;
    Runnable sheet=pendingSheet;
    pendingSheet=null;
    sheet.run();
  }
  @Override protected void onResume(){
    super.onResume();
    getWindow().getDecorView().post(this::presentPendingSheet);
  }
  @Override public void onWindowFocusChanged(boolean focused){
    super.onWindowFocusChanged(focused);
    if(focused)presentPendingSheet();
  }

  private static int tone(int light,int dark){return ReferenceUi.tone(light,dark);}
  private static int appleRedText(){return ReferenceUi.redInk();}
  private static int appleSecondary(){return ReferenceUi.secondaryInk();}
  private static int appleChevron(){return ReferenceUi.chevronInk();}

  private void styleAppleSheet(ReferenceUi.Modal dialog){
    dialog.root.setBackground(new ReferenceUi.CardSurfaceDrawable(this,24f,0xfff2f3f6,0xff121318));
    dialog.root.setClipChildren(false);
    dialog.head.setClipChildren(false);dialog.head.setClipToPadding(false);
  }
  private Drawable sheetGroupCard(){
    return new ReferenceUi.CardSurfaceDrawable(this,20f);
  }
  private void stylePrimary(Button button){
    ReferenceUi.stylePill(button,true,false);
  }
  private void styleGrayButton(Button button){
    ReferenceUi.stylePill(button,false,false);
  }
  private void applyEnvMonogram(LinearLayout group,String envName){
    View last=group.getChildAt(group.getChildCount()-1);
    if(!(last instanceof ViewGroup))return;
    ViewGroup row=(ViewGroup)last;
    if(row.getChildCount()==0)return;
    String trimmed=envName==null?"":envName.trim();
    String ch=trimmed.isEmpty()?"环":trimmed.substring(0,trimmed.offsetByCodePoints(0,1));
    TextView badge=ReferenceUi.workspaceText(this,ch,14,tone(0xff4a4e59,0xffd0d4de),true);
    badge.setGravity(Gravity.CENTER);
    badge.setBackground(new ReferenceSurfaces.AdaptiveSurface(this,9,0xfff8fafc,0xff232732,0x12111827,0x1affffff));
    badge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    int sz=dp(32);
    row.removeViewAt(0);
    row.addView(badge,0,new LinearLayout.LayoutParams(sz,sz));
    View tail=row.getChildAt(row.getChildCount()-1);
    if(tail instanceof ImageView){
      ((ImageView)tail).setImageDrawable(new Ui.Icon("chevron-right",appleChevron()));
    }
  }

  void chooseBackupFile(){
    if(busy||picker!=0)return;
    clearPending();
    try{
      picker=IMPORT;
      startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
          .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),IMPORT);
    }catch(Exception failure){
      picker=0;
      message("设备没有可用的文件选择器");
    }
  }
  private int dp(int size){return DesignUi.dp(this,size);}
  private TextView detailRow(LinearLayout rows,String label,String value){
    if(rows.getChildCount()>0){
      View rule=new View(this);
      rule.setBackgroundColor(ReferenceUi.dividerColor());
      rule.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      rows.addView(rule,new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(ReferenceUi.dpF(this,0.5f)))));
    }
    LinearLayout row=DesignUi.row(this);
    row.setGravity(Gravity.TOP);
    row.setBaselineAligned(true);
    row.setPadding(0,dp(10),0,dp(10));
    TextView name=ReferenceUi.crisp(ReferenceUi.workspaceText(this,label,ReferenceUi.ACTION_SIZE,ReferenceUi.specKeyInk(),false));
    name.setTypeface(ReferenceUi.TYPE_REGULAR);
    name.setPaddingRelative(0,0,dp(10),0);
    row.addView(name,new LinearLayout.LayoutParams(dp(78),-2));
    TextView content=ReferenceUi.prose(ReferenceUi.workspaceText(this,value,ReferenceUi.BODY_SIZE,DesignUi.TEXT,false));
    content.setTypeface(ReferenceUi.TYPE_MEDIUM);
    row.addView(content,new LinearLayout.LayoutParams(0,-2,1));
    rows.addView(row,new LinearLayout.LayoutParams(-1,-2));
    return content;
  }
  boolean active(long serial){return serial==owner&&!isFinishing()&&!isDestroyed();}
  void message(String text){
    if(isFinishing()||isDestroyed())return;
    screen.message(text);
  }
  void chooseSource(){
    if(busy||picker!=0)return;clearPending();busy=true;long serial=owner;message("正在读取环境列表…");
    worker.execute(()->{
      List<String> names=new ArrayList<>();List<EnvironmentSpec.Identity> identities=new ArrayList<>();boolean read=false;
      try{if(!active(serial))return;ProfileCatalog catalog=ProfileCatalog.get(this);JSONArray rows=catalog.list();for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(!AppSettings.selectable(row))continue;identities.add(catalog.identity(row.optInt("slot")));names.add(row.optString("name"));}read=true;}catch(Exception ignored){}
      boolean complete=read;runOnUiThread(()->{if(!active(serial))return;busy=false;if(!complete){message("环境列表暂时无法读取，请重试");return;}message("");ReferenceUi.Modal dialog=new ReferenceUi.Modal(this,"选择备份环境").asSheet();
        styleAppleSheet(dialog);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if(!names.isEmpty()){
          LinearLayout list=DesignUi.column(this);
          list.setBackground(sheetGroupCard());
          list.setClipToOutline(true);
          for(int i=0;i<names.size();i++){
            EnvironmentSpec.Identity expected=identities.get(i);
            SettingsWorkspaceStyle.row(this,list,names.get(i),"","window",()->{
              dialog.dismiss();
              password(true,secret->export(expected,secret));
            });
            applyEnvMonogram(list,names.get(i));
          }
          dialog.body.addView(list,new LinearLayout.LayoutParams(-1,-2));
        }
        if(names.isEmpty())dialog.body.addView(ReferenceUi.modalEmpty(this,"window","暂时没有可用环境","请先在环境列表创建至少一个环境，再导出加密配置备份。"),new LinearLayout.LayoutParams(-1,-2));
        whenUnlocked(dialog::show);
      });
    });
  }
  interface PasswordAction {void run(char[] secret);}
  void password(boolean creating,PasswordAction action){
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(this,creating?"加密备份":"打开加密备份");
    dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    LinearLayout card=ReferenceUi.modalGroup(this);
    boolean openingAge=!creating&&AgeV1Codec.isAgeV1File(pending);
    boolean openingPortable=!creating&&!openingAge&&EnvironmentBundleCodec.isV2(pending);
    int minLen=(openingAge||openingPortable)?1:!creating&&EnvironmentBundleCodec.isPcenvFile(pending)?EnvironmentBundleCodec.MIN_PASSWORD_LEN:10;
    String hint=openingAge?"输入 .lpenv 加密口令（标准 age 格式）":openingPortable?"输入原口令，保留首尾空格":minLen+"–256 个字符";
    EditText password=ReferenceUi.modalInput(card,"备份密码","",hint,false);
    password.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
    password.setSaveEnabled(false);
    if(!openingPortable&&!openingAge)password.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(256)});
    DesignUi.visiblePassword(password);
    ReferenceUi.PasswordMeter meter=creating?new ReferenceUi.PasswordMeter(this):null;
    if(meter!=null)card.addView(meter.view,new LinearLayout.LayoutParams(-1,-2));
    EditText repeat=creating?ReferenceUi.modalInput(card,"再次输入密码","","再次输入相同密码",false):null;
    if(repeat!=null){
      repeat.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
      repeat.setSaveEnabled(false);
      repeat.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(256)});
      repeat.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
      DesignUi.visiblePassword(repeat);
    }else password.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
    ReferenceUi.MatchStatus matchStatus=creating?new ReferenceUi.MatchStatus(this):null;
    if(matchStatus!=null)card.addView(matchStatus.view,new LinearLayout.LayoutParams(-1,-2));
    dialog.body.addView(card,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalFooterNote(dialog.body,creating?"请妥善保管加密密码，遗忘后将无法找回或解密。":"输入创建备份时使用的密码，解密后可先查看恢复预览。");
    TextView error=ReferenceUi.modalErrorBanner(dialog.body);
    android.text.TextWatcher clearFieldErr=new android.text.TextWatcher(){
      @Override public void beforeTextChanged(CharSequence s,int st,int c,int a){}
      @Override public void onTextChanged(CharSequence s,int st,int b,int c){
        if(password.getBackground() instanceof ReferenceUi.FieldWell)((ReferenceUi.FieldWell)password.getBackground()).setError(false);
        if(repeat!=null&&repeat.getBackground() instanceof ReferenceUi.FieldWell)((ReferenceUi.FieldWell)repeat.getBackground()).setError(false);
        if(error.getVisibility()==View.VISIBLE)error.setVisibility(View.GONE);
        if(meter!=null)meter.update(password.getText());
        if(matchStatus!=null)matchStatus.update(password.getText(),repeat!=null?repeat.getText():"",false);
      }
      @Override public void afterTextChanged(android.text.Editable e){}
    };
    password.addTextChangedListener(clearFieldErr);
    if(repeat!=null)repeat.addTextChangedListener(clearFieldErr);
    dialog.setOnDismissListener(d->{password.setText("");if(repeat!=null)repeat.setText("");});
    dialog.buttons("取消",dialog::dismiss,creating?"选择保存位置":"解密并预览",()->{
      int length=password.length();
      if(length<minLen||(!openingPortable&&!openingAge&&length>256)){
        if(meter!=null)meter.update(password.getText());
        else{error.setText(minLen==10?getString(R.string.backup_password_length_error):hint);error.setVisibility(View.VISIBLE);}
        if(password.getBackground() instanceof ReferenceUi.FieldWell)((ReferenceUi.FieldWell)password.getBackground()).setError(true);
        ReferenceUi.hapticReject(password);password.requestFocus();dialog.resize();return;
      }
      boolean matching=true;
      if(repeat!=null){
        matching=repeat.length()==length;
        for(int i=0;matching&&i<length;i++)matching=password.getText().charAt(i)==repeat.getText().charAt(i);
      }
      if(!matching){
        if(matchStatus!=null)matchStatus.update(password.getText(),repeat.getText(),true);
        else{error.setText(R.string.backup_password_mismatch);error.setVisibility(View.VISIBLE);}
        if(repeat.getBackground() instanceof ReferenceUi.FieldWell)((ReferenceUi.FieldWell)repeat.getBackground()).setError(true);
        ReferenceUi.hapticReject(repeat);repeat.requestFocus();dialog.resize();return;
      }
      ReferenceUi.hapticConfirm(dialog.root);
      char[] secret=new char[length];password.getText().getChars(0,length,secret,0);dialog.dismiss();action.run(secret);
    });
    dialog.show();
    dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
    password.requestFocus();
  }
  void chooseLpenvExportSource(){
    if(busy||picker!=0)return;
    clearPending();busy=true;long serial=owner;message("正在读取可导出环境…");
    worker.execute(()->{
      List<SyncedEnvironmentCatalog.Record> synced=SyncedEnvironmentCatalog.get(this).list();
      List<String> localNames=new ArrayList<>();
      List<EnvironmentSpec.Identity> localIds=new ArrayList<>();
      try{
        if(!active(serial))return;
        JSONArray rows=ProfileCatalog.get(this).list();
        for(int i=0;i<rows.length();i++){
          JSONObject row=rows.optJSONObject(i);
          if(!AppSettings.selectable(row))continue;
          localIds.add(new EnvironmentSpec.Identity(row.getInt("slot"),row.getInt("generation"),row.getString("environmentId")));
          localNames.add(row.optString("name"));
        }
      }catch(Exception ignored){}
      runOnUiThread(()->{
        if(!active(serial))return;
        busy=false;message("");
        ReferenceUi.Modal dialog=new ReferenceUi.Modal(this,"导出跨端加密包 (.lpenv · age)").asSheet();
        styleAppleSheet(dialog);
        if(dialog.getWindow()!=null)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout list=DesignUi.column(this);
        list.setBackground(sheetGroupCard());
        list.setClipToOutline(true);
        boolean any=false;
        if(!synced.isEmpty()){
          any=true;
          SettingsWorkspaceStyle.row(this,list,"全部电脑同步环境（"+synced.size()+" 个）","完整保留桌面 46 项指纹 · 标准 age 加密","window",()->{
            dialog.dismiss();
            password(true,secret->exportLpenvSyncedAll(secret));
          });
          applyEnvMonogram(list,"电");
        }
        for(int i=0;i<localNames.size();i++){
          any=true;
          EnvironmentSpec.Identity id=localIds.get(i);
          String nm=localNames.get(i);
          SettingsWorkspaceStyle.row(this,list,nm,"导出本机环境为跨端 .lpenv 包","window",()->{
            dialog.dismiss();
            password(true,secret->exportLpenvLocalSlot(id,nm,secret));
          });
          applyEnvMonogram(list,nm);
        }
        if(any){
          dialog.body.addView(list,new LinearLayout.LayoutParams(-1,-2));
        }else{
          dialog.body.addView(ReferenceUi.modalEmpty(this,"window","暂时没有可导出的环境","请先创建本机环境或从电脑同步环境后再导出 .lpenv。"),new LinearLayout.LayoutParams(-1,-2));
        }
        whenUnlocked(dialog::show);
      });
    });
  }

  private void exportLpenvSyncedAll(char[] secret){
    if(busy||picker!=0){Arrays.fill(secret,'\0');return;}
    busy=true;long serial=owner;message("正在生成标准 age 跨端加密包 (.lpenv)…");
    worker.execute(()->{
      byte[] encrypted=null;String error="";
      try{
        if(!active(serial))return;
        List<JSONObject> payloads=SyncedEnvironmentCatalog.get(this).loadAllPayloads();
        if(payloads.isEmpty())throw new IOException("当前没有已同步的电脑环境载荷");
        encrypted=LumaLinkProtocol.encryptLpenvWithPassphrase(payloads,secret);
      }catch(Exception failure){
        error="导出 .lpenv 失败："+(failure.getMessage()==null?"请重试":failure.getMessage());
      }finally{
        Arrays.fill(secret,'\0');
      }
      byte[] ready=encrypted;String issue=error;
      runOnUiThread(()->{
        if(!active(serial)){if(ready!=null)Arrays.fill(ready,(byte)0);return;}
        busy=false;
        if(!issue.isEmpty()||ready==null){message(issue.isEmpty()?"导出失败":issue);return;}
        pendingExport=ready;pendingExportIsPcenv=false;pendingExportIsLpenv=true;
        chooseDestination("LumaPocket-Synced"+LumaLinkProtocol.LPENV_EXTENSION,"请选择 .lpenv 跨端加密包保存位置（"+Math.max(1,ready.length/1024)+" KB）");
      });
    });
  }

  private void exportLpenvLocalSlot(EnvironmentSpec.Identity expected,String envName,char[] secret){
    if(busy||picker!=0){Arrays.fill(secret,'\0');return;}
    busy=true;long serial=owner;message("正在打包本机环境为跨端 .lpenv（标准 age）…");
    worker.execute(()->{
      byte[] encrypted=null;String error="";String safeTag="env"+(expected.slot+1);
      try{
        if(!active(serial))return;
        Context envCtx=Profiles.context(this,expected.slot);
        EnvironmentSpecRuntime.requireIdentity(envCtx,expected);
        JSONObject row=ProfileCatalog.get(this).item(expected.slot);
        String name=row!=null?row.optString("name",envName):envName;
        String group=row!=null?row.optString("group",""):"";
        String note=row!=null?row.optString("note",""):"";
        boolean fav=row!=null&&row.optBoolean("favorite",false);
        String homeUrl=BrowserPreferences.home(envCtx);
        List<EnvironmentVaultCodec.Entry> localVault=EnvironmentVaultStore.load(this,expected.slot);
        List<LumaLinkProtocol.SyncVaultEntry> syncVault=new ArrayList<>(localVault.size());
        for(EnvironmentVaultCodec.Entry e:localVault){
          String url=e.domain.isEmpty()?"":"https://"+e.domain;
          syncVault.add(new LumaLinkProtocol.SyncVaultEntry(e.id,e.title,url,e.domain,e.username,e.password,e.totpSecret,e.note,e.updatedAtMs,false));
        }
        ProfileChatPrefs chatPrefs=ProfileChatPrefs.read(this,expected.slot);
        String proxyUrl=chatPrefs!=null?chatPrefs.proxy:"";
        JSONObject payload=LumaLinkProtocol.buildLocalSlotPayload(
            expected.environmentId,name,group,note,fav,homeUrl,
            Collections.emptyList(),syncVault,new JSONArray(),null,proxyUrl,Collections.emptyList());
        encrypted=LumaLinkProtocol.encryptLpenvWithPassphrase(Collections.singletonList(payload),secret);
        String cleanTitle=name.replaceAll("[\\\\/:*?\"<>|\\s]+","-");
        if(!cleanTitle.isEmpty())safeTag=cleanTitle;
      }catch(Exception failure){
        error="导出 .lpenv 失败："+(failure.getMessage()==null?"请重试":failure.getMessage());
      }finally{
        Arrays.fill(secret,'\0');
      }
      byte[] ready=encrypted;String issue=error;String tag=safeTag;
      runOnUiThread(()->{
        if(!active(serial)){if(ready!=null)Arrays.fill(ready,(byte)0);return;}
        busy=false;
        if(!issue.isEmpty()||ready==null){message(issue.isEmpty()?"导出失败":issue);return;}
        pendingExport=ready;pendingExportIsPcenv=false;pendingExportIsLpenv=true;
        chooseDestination("PocketChat-"+tag+LumaLinkProtocol.LPENV_EXTENSION,"请选择 .lpenv 跨端加密包保存位置（"+Math.max(1,ready.length/1024)+" KB）");
      });
    });
  }

  void choosePcenvSource(boolean portableMode){
    if(busy||picker!=0)return;clearPending();busy=true;long serial=owner;message("正在读取环境列表…");
    worker.execute(()->{
      List<String> names=new ArrayList<>();
      List<EnvironmentSpec.Identity> identities=new ArrayList<>();
      boolean read=false;
      try{
        if(!active(serial))return;
        JSONArray rows=ProfileCatalog.get(this).list();
        for(int i=0;i<rows.length();i++){
          JSONObject row=rows.getJSONObject(i);
          if(!AppSettings.selectable(row))continue;
          identities.add(new EnvironmentSpec.Identity(row.getInt("slot"),row.getInt("generation"),row.getString("environmentId")));
          names.add(row.optString("name"));
        }
        read=true;
      }catch(Exception ignored){}
      boolean complete=read;runOnUiThread(()->{if(!active(serial))return;busy=false;if(!complete){message("环境列表暂时无法读取，请重试");return;}message("");ReferenceUi.Modal dialog=new ReferenceUi.Modal(this,"选择要打包的环境").asSheet();
        styleAppleSheet(dialog);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if(!names.isEmpty()){
          LinearLayout list=DesignUi.column(this);
          list.setBackground(sheetGroupCard());
          list.setClipToOutline(true);
          for(int i=0;i<names.size();i++){
            EnvironmentSpec.Identity expected=identities.get(i);
            SettingsWorkspaceStyle.row(this,list,names.get(i),"选择 .pcenv 打包方式","window",()->{
              dialog.dismiss();
              openPcenvExportOptions(expected,false,portableMode);
            });
            applyEnvMonogram(list,names.get(i));
          }
          dialog.body.addView(list,new LinearLayout.LayoutParams(-1,-2));
        }else{
          dialog.body.addView(ReferenceUi.modalEmpty(this,"window","暂时没有可用环境","请先创建至少一个环境。"),new LinearLayout.LayoutParams(-1,-2));
        }
        whenUnlocked(dialog::show);
      });
    });
  }

  static Intent exportIntent(android.content.Context host,EnvironmentSpec.Identity id,boolean cookies){
    return new Intent(host,EnvironmentConfigBackupActivity.class)
        .putExtra(EXTRA_BUNDLE_SLOT,id.slot).putExtra("expectedGeneration",id.generation)
        .putExtra("expectedEnvironment",id.environmentId).putExtra(EXTRA_BUNDLE_HAS_COOKIES,cookies);
  }

  void openPcenvExportOptions(int slot,boolean hasStagedCookies){
    EnvironmentSpec.Identity expected;
    try{expected=ProfileCatalog.get(this).identity(slot);}
    catch(Exception unavailable){message("环境已变化，请重新选择。");return;}
    if(expected.generation!=getIntent().getIntExtra("expectedGeneration",-1)
        ||!expected.environmentId.equals(getIntent().getStringExtra("expectedEnvironment"))){
      message("环境已变化，请重新选择。");return;
    }
    openPcenvExportOptions(expected,hasStagedCookies,true);
  }

  private void openPcenvExportOptions(EnvironmentSpec.Identity expected,boolean hasStagedCookies,boolean portableMode){
    if(busy||picker!=0||isFinishing()||isDestroyed())return;
    int slot=expected.slot;
    try{EnvironmentSpecRuntime.requireIdentity(Profiles.context(this,slot),expected);}
    catch(Exception unavailable){message("环境已变化，请重新选择。");return;}
    String envName=Profiles.display(this,slot);
    int vaultCount=EnvironmentVaultStore.count(this,slot);
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(this,"打包 .pcenv · "+envName).asSheet();
    if(dialog.getWindow()!=null)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    boolean available=PocketRustCore.isNativeActive();
    dialog.note(available?"跨端包仅含名称、地区标签、指纹和拦截白名单。Linux 机型会映射为 Windows。关闭跨端模式可选 Android 全量备份。":"当前使用 Android 全量备份 v1。跨端包需要 Rust 内核。");
    LinearLayout modeCard=ReferenceUi.modalGroup(this);
    boolean portableSelected=available&&portableMode;
    CompoundButton portable=ReferenceUi.modalSwitchRow(modeCard,"PCENV.v2 · 与 iPad 互通",portableSelected);
    portable.setEnabled(available);
    dialog.body.addView(modeCard,new LinearLayout.LayoutParams(-1,-2));

    LinearLayout optsCard=ReferenceUi.modalGroup(this);
    CompoundButton swFp=ReferenceUi.modalSwitchRow(optsCard,"精细指纹策略（机型/时区/语言/定位/WebGL）",true);
    CompoundButton swNet=ReferenceUi.modalSwitchRow(optsCard,"网络线路与自定义 DoH 策略",true);
    CompoundButton swBm=ReferenceUi.modalSwitchRow(optsCard,"书签收藏与追踪拦截白名单",true);
    CompoundButton swCk=hasStagedCookies?ReferenceUi.modalSwitchRow(optsCard,"当前环境 Cookie 登录会话（已就绪）",true):null;
    CompoundButton swVault=ReferenceUi.modalSwitchRow(optsCard,"本环境密码本与 2FA 密钥（"+vaultCount+" 条）",vaultCount>0);
    dialog.body.addView(optsCard,new LinearLayout.LayoutParams(-1,-2));
    optsCard.setVisibility(portableSelected?View.GONE:View.VISIBLE);
    portable.setOnCheckedChangeListener((button,checked)->{
      ReferenceUi.hapticTick(button);
      optsCard.setVisibility(checked?View.GONE:View.VISIBLE);
      dialog.resize();
    });
    if(!hasStagedCookies){
      ReferenceUi.modalFooterNote(dialog.body,"提示：Android 全量备份如需打包登录 Cookie，请从该环境的「浏览器菜单 → 打包迁移此环境 (.pcenv)」进入。");
    }
    dialog.buttons("取消",dialog::dismiss,"设置密码并导出",()->{
      EnvironmentBundleManager.ExportOptions opts=new EnvironmentBundleManager.ExportOptions();
      opts.portable=portable.isChecked();
      opts.includeFingerprint=swFp.isChecked();
      opts.includeNetwork=swNet.isChecked();
      opts.includeBookmarks=swBm.isChecked();
      opts.includeAdBlock=swBm.isChecked();
      opts.includeCookies=swCk!=null&&swCk.isChecked();
      opts.includeVault=swVault.isChecked();
      dialog.dismiss();
      password(true,secret->exportPcenv(expected,opts,hasStagedCookies,secret));
    });
    dialog.show();
  }

  void exportPcenv(EnvironmentSpec.Identity expected,EnvironmentBundleManager.ExportOptions opts,boolean readStagedCookies,char[] password){
    if(busy||picker!=0){Arrays.fill(password,'\0');return;}
    int slot=expected.slot;
    busy=true;long serial=owner;message("正在加密打包 .pcenv 环境迁移包…");
    worker.execute(()->{
      byte[] encrypted=null;String error="";String safeName="env"+(slot+1);
      try{
        if(!active(serial))return;
        Context source=Profiles.context(this,slot);
        EnvironmentSpecRuntime.requireIdentity(source,expected);
        String cookiesJson="";
        if(readStagedCookies){
          try{
            SecretStore st=new SecretStore(Profiles.context(this,slot));
            byte[] rawCk=!opts.portable&&opts.includeCookies?st.get(EXPORT_COOKIES_SLOT):null;
            st.remove(EXPORT_COOKIES_SLOT);
            if(rawCk!=null&&rawCk.length>0){
              cookiesJson=new String(rawCk,java.nio.charset.StandardCharsets.UTF_8);
              Arrays.fill(rawCk,(byte)0);
            }
          }catch(Exception ignored){}
        }
        EnvironmentBundleCodec.Bundle bundle=EnvironmentBundleManager.capture(this,slot,opts,cookiesJson);
        EnvironmentSpecRuntime.requireIdentity(source,expected);
        String cleanTitle=bundle.envName.replaceAll("[\\\\/:*?\"<>|\\s]+","-");
        if(!cleanTitle.isEmpty())safeName=cleanTitle;
        encrypted=EnvironmentBundleCodec.encrypt(bundle,password);
      }catch(Exception failure){
        error="环境打包失败："+(failure.getMessage()==null?"请重试":failure.getMessage());
      }finally{
        Arrays.fill(password,'\0');
      }
      byte[] ready=encrypted;String issue=error;String fileTag=safeName;
      runOnUiThread(()->{
        if(!active(serial)){if(ready!=null)Arrays.fill(ready,(byte)0);return;}
        busy=false;
        if(!issue.isEmpty()||ready==null){message(issue.isEmpty()?"打包失败，请重试":issue);return;}
        pendingExport=ready;
        pendingExportIsPcenv=true;
        pendingExportIsLpenv=false;
        chooseDestination("PocketChat-"+fileTag+".pcenv","请选择 .pcenv 迁移包保存位置（"+Math.max(1,ready.length/1024)+" KB）");
      });
    });
  }

  void export(EnvironmentSpec.Identity expected,char[] password){
    if(busy||picker!=0){Arrays.fill(password,'\0');return;}busy=true;long serial=owner;message("正在加密配置…");
    worker.execute(()->{
      byte[] encrypted=null;String error="";try{if(!active(serial))return;Context source=Profiles.context(this,expected.slot);encrypted=EnvironmentConfigBackup.encrypt(EnvironmentConfigTransfer.capture(source,expected),password);}catch(Exception failure){error="配置读取或加密失败，未生成备份，请重试";}finally{Arrays.fill(password,'\0');}
      byte[] ready=encrypted;String issue=error;runOnUiThread(()->{if(!active(serial)){if(ready!=null)Arrays.fill(ready,(byte)0);return;}busy=false;if(!issue.isEmpty()){message(issue);return;}pendingExport=ready;pendingExportIsPcenv=false;pendingExportIsLpenv=false;
        chooseDestination("PocketChat-环境配置.pocketcfg","请选择备份保存位置");
      });
    });
  }
  private void chooseDestination(String fileName,String prompt){
    whenUnlocked(()->{
      try{
        picker=EXPORT;
        startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/octet-stream")
            .putExtra(Intent.EXTRA_TITLE,fileName),EXPORT);
        message(prompt);
      }catch(Exception failure){
        picker=0;clearPendingExport();message("设备没有可用的文件保存器");
      }
    });
  }
  @Override protected void onSaveInstanceState(Bundle state){
    super.onSaveInstanceState(state);
    state.putBoolean("directExportPending",directExportPending);
    state.putBoolean(IMPORT_PICKER_PENDING,picker==IMPORT);
    if(picker==EXPORT){
      state.putBoolean(EXPORT_PICKER_PENDING,true);
      if(validExport(pendingExport)&&pendingExport.length<=256*1024)state.putByteArray(EXPORT_CIPHERTEXT,pendingExport.clone());
    }
  }
  static boolean validExport(byte[] encrypted){
    return encrypted!=null&&encrypted.length>=EnvironmentConfigBackup.HEADER+17
        &&encrypted.length<=(AgeV1Codec.isAgeV1File(encrypted)?LumaLinkProtocol.MAX_LPENV_CIPHERTEXT_BYTES:EnvironmentBundleCodec.MAX_ENCRYPTED_BYTES);
  }
  @Override protected void onActivityResult(int request,int code,Intent data){
    super.onActivityResult(request,code,data);if((request!=EXPORT&&request!=IMPORT)||picker!=request)return;picker=0;
    if(code!=RESULT_OK||data==null||data.getData()==null){if(request==EXPORT){clearPendingExport();message("已取消保存备份");}return;}Uri uri=data.getData();
    if(!"content".equals(uri.getScheme())||uri.getAuthority()==null||uri.getAuthority().startsWith(getPackageName()+".")){if(request==EXPORT)clearPendingExport();message("请选择系统文件提供者中的文件");return;}
    if(busy)return;busy=true;long serial=owner;
    if(request==EXPORT){if(!validExport(pendingExport)){clearPendingExport();busy=false;message("备份任务已失效，请删除空文件后重新导出");return;}byte[] bytes=pendingExport;boolean isPcenv=pendingExportIsPcenv;boolean isLpenv=pendingExportIsLpenv;pendingExport=null;pendingExportIsPcenv=false;pendingExportIsLpenv=false;message("正在保存备份…");worker.execute(()->{
      boolean written=false,verified=false;try{try(OutputStream stream=getContentResolver().openOutputStream(uri,"w")){if(stream==null)throw new IOException();stream.write(bytes);stream.flush();}written=true;
        try(InputStream stream=getContentResolver().openInputStream(uri)){byte[] reread=EnvironmentBundleCodec.readBounded(stream);try{verified=java.security.MessageDigest.isEqual(bytes,reread);}finally{Arrays.fill(reread,(byte)0);}}
      }catch(Exception ignored){}finally{Arrays.fill(bytes,(byte)0);}
      boolean accepted=written,complete=verified;runOnUiThread(()->{if(!active(serial))return;busy=false;message(complete?(isLpenv?"跨端加密包 (.lpenv · 标准 age) 已保存并回读校验一致，可直接导入 Windows LumaBrowse。":isPcenv?"环境迁移包 (.pcenv) 已保存并回读校验一致，请妥善保管加密密码。":"轻量模板备份已保存并读回核对，请保管密码。"):accepted?"文件已交给保存器，但读回未确认，请检查备份文件并重试。":"备份写入未完成，请删除不完整文件后重试");});
    });}else{message("正在读取备份…");worker.execute(()->{
      byte[] bytes=null;try{if(!active(serial))return;try(InputStream stream=getContentResolver().openInputStream(uri)){bytes=EnvironmentBundleCodec.readBounded(stream);}}catch(Exception ignored){}
      byte[] ready=bytes;runOnUiThread(()->{
        if(!active(serial)){if(ready!=null)Arrays.fill(ready,(byte)0);return;}
        busy=false;
        if(ready==null||ready.length==0){message("备份不可读取或超过体积上限，原环境未改变");return;}
        if(!AgeV1Codec.isAgeV1File(ready)&&EnvironmentBundleCodec.isV2(ready)&&!PocketRustCore.isNativeActive()){
          Arrays.fill(ready,(byte)0);message("PCENV.v2 需要 Rust 内核，原环境未改变");return;
        }
        pending=ready;
        whenUnlocked(()->password(false,this::decrypt));
      });
    });}
  }
  void decrypt(char[] password){
    byte[] bytes=pending;pending=null;if(busy||bytes==null){Arrays.fill(password,'\0');message("请重新选择备份文件");return;}busy=true;long serial=owner;message("正在解密并验证…");
    worker.execute(()->{
      boolean isLpenv=AgeV1Codec.isAgeV1File(bytes);
      boolean isPcenv=!isLpenv&&EnvironmentBundleCodec.isPcenvFile(bytes);
      LumaLinkProtocol.LpenvBundle lpenvBundle=null;
      EnvironmentBundleCodec.Bundle bundle=null;
      EnvironmentConfigBackup.Config config=null;
      try{
        if(!active(serial))return;
        if(isLpenv)lpenvBundle=LumaLinkProtocol.decryptLpenvWithPassphrase(bytes,password);
        else if(isPcenv)bundle=EnvironmentBundleCodec.decrypt(bytes,password);
        else config=EnvironmentConfigBackup.decrypt(bytes,password);
      }catch(Exception ignored){}
      finally{Arrays.fill(password,'\0');Arrays.fill(bytes,(byte)0);}
      LumaLinkProtocol.LpenvBundle safeLpenv=lpenvBundle;
      EnvironmentBundleCodec.Bundle safeBundle=bundle;
      EnvironmentConfigBackup.Config safeConfig=config;
      runOnUiThread(()->{
        if(!active(serial))return;
        busy=false;
        if(safeLpenv!=null){whenUnlocked(()->previewLpenv(safeLpenv));return;}
        if(safeBundle!=null){whenUnlocked(()->previewPcenv(safeBundle));return;}
        if(safeConfig!=null){whenUnlocked(()->preview(safeConfig));return;}
        message("密码不正确、文件已损坏或版本不支持，原环境未改变");
      });
    });
  }

  void previewLpenv(LumaLinkProtocol.LpenvBundle bundle){
    SyncedEnvironmentCatalog catalog=SyncedEnvironmentCatalog.get(this);
    int newCount=0,updateCount=0;
    StringBuilder diffText=new StringBuilder();
    for(int i=0;i<bundle.environments.size();i++){
      JSONObject env=bundle.environments.get(i);
      String uuid=env.optString("syncUuid","");
      JSONObject id=env.optJSONObject("identity");
      String name=id!=null?id.optString("name","电脑环境"):"电脑环境";
      SyncedEnvironmentCatalog.Record existing=catalog.find(uuid);
      if(existing==null)newCount++; else updateCount++;
      if(i<6){
        if(i>0)diffText.append('\n');
        int cks=env.optJSONArray("cookies")!=null?env.optJSONArray("cookies").length():0;
        int vts=env.optJSONArray("vault")!=null?env.optJSONArray("vault").length():0;
        diffText.append(existing==null?"[新增] ":"[更新] ").append(name)
            .append(" · ").append(cks).append(" Cookie · ").append(vts).append(" 账号/2FA");
      }
    }
    if(bundle.environments.size()>6){
      diffText.append("\n… 共 ").append(bundle.environments.size()).append(" 个环境");
    }

    ReferenceUi.Modal dialog=new ReferenceUi.Modal(this,"导入跨端加密包 (.lpenv · age)");
    styleAppleSheet(dialog);
    if(dialog.getWindow()!=null)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    LinearLayout summary=DesignUi.column(this);
    summary.setBackground(sheetGroupCard());
    summary.setPadding(dp(16),dp(4),dp(16),dp(4));
    detailRow(summary,"包含内容",bundle.summaryText()).setTextIsSelectable(true);
    detailRow(summary,"差异预览","新增 "+newCount+" 个 · 更新 "+updateCount+" 个");
    detailRow(summary,"环境清单",diffText.toString()).setTextIsSelectable(true);
    dialog.body.addView(summary,new LinearLayout.LayoutParams(-1,-2));

    LinearLayout guarantee=ReferenceUi.modalBanner(this,"shield","导入至「电脑互通」独立栏，原 8 个本机环境零影响",
        "所有 Cookie、2FA 凭据均以 AndroidKeyStore 加密存盘；桌面端 46 项指纹原样透传保留，账号冲突自动生成冲突副本。",true);
    LinearLayout.LayoutParams gp=new LinearLayout.LayoutParams(-1,-2);
    gp.topMargin=dp(10);
    dialog.body.addView(guarantee,gp);

    TextView error=ReferenceUi.modalErrorBanner(dialog.body);
    dialog.buttons("取消",dialog::dismiss,"导入至「电脑互通」栏",()->{
      if(busy)return;
      busy=true;long serial=owner;dialog.primary().setEnabled(false);
      error.setTextColor(appleSecondary());error.setText("正在加密导入跨端环境…");error.setVisibility(View.VISIBLE);dialog.resize();
      worker.execute(()->{
        int imported=0;String issue="";
        try{
          if(!active(serial))return;
          for(JSONObject env:bundle.environments){
            catalog.upsertPayload(env,"",false);
            imported++;
          }
          LumaLinkManager.notifyListeners();
        }catch(Exception failure){
          issue=failure.getMessage()==null?"导入未完成，原环境未改变":failure.getMessage();
        }
        int doneCount=imported;String problem=issue;
        runOnUiThread(()->{
          if(!active(serial))return;
          busy=false;
          if(!problem.isEmpty()){
            if(dialog.isShowing()){
              dialog.primary().setEnabled(true);error.setTextColor(appleRedText());error.setText(problem);
              error.setVisibility(View.VISIBLE);ReferenceUi.hapticReject(dialog.root);dialog.resize();
            }else message(problem);
            return;
          }
          ReferenceUi.hapticConfirm(dialog.root);
          dialog.dismiss();
          message("已成功导入 "+doneCount+" 个跨端环境至「电脑互通」栏，本机 8 个原生槽位零受影响！");
        });
      });
    });
    styleGrayButton((Button)dialog.footer.getChildAt(0));
    stylePrimary(dialog.primary());
    dialog.show();
  }

  void previewPcenv(EnvironmentBundleCodec.Bundle bundle){
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(this,bundle.portableProfile!=null?"恢复跨端配置 · PCENV.v2":"恢复全量环境 (.pcenv)");
    styleAppleSheet(dialog);
    if(dialog.getWindow()!=null)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    LinearLayout summary=DesignUi.column(this);
    summary.setBackground(sheetGroupCard());
    summary.setPadding(dp(16),dp(4),dp(16),dp(4));
    detailRow(summary,"原环境名称",bundle.envName).setTextIsSelectable(true);
    if(!bundle.portableRegion.isEmpty())detailRow(summary,"地区标签",bundle.portableRegion);
    detailRow(summary,"包含内容",bundle.previewSummary()).setTextIsSelectable(true);
    if(!bundle.appVersion.isEmpty())detailRow(summary,"导出版本","PocketChat "+bundle.appVersion);
    dialog.body.addView(summary,new LinearLayout.LayoutParams(-1,-2));

    LinearLayout nameCard=ReferenceUi.modalGroup(this);
    EditText nameInput=ReferenceUi.modalInput(nameCard,"新环境名称",bundle.envName,"输入 1–24 字名称",true);
    nameInput.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(24)});
    LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(-1,-2);
    np.topMargin=dp(10);
    dialog.body.addView(nameCard,np);

    LinearLayout guarantee=ReferenceUi.modalBanner(this,"shield","将创建独立新环境，现有环境零影响",
        bundle.portableProfile!=null?"将匹配 Chromium 机型并生成新种子，iPadOS 映射为 macOS。Android 白名单也放行子域名，请在浏览前核对网络和白名单。":"导入后自动生成全新硬件指纹种子；如含迁移 Cookie，首次打开该环境浏览器时将自动还原至独立 CefriumProfile。",true);
    LinearLayout.LayoutParams gp=new LinearLayout.LayoutParams(-1,-2);
    gp.topMargin=dp(10);
    dialog.body.addView(guarantee,gp);

    TextView error=ReferenceUi.modalErrorBanner(dialog.body);
    dialog.buttons("取消",dialog::dismiss,"导入并创建新环境",()->{
      if(busy)return;
      String targetName=nameInput.getText().toString().trim();
      if(targetName.isEmpty())targetName=bundle.envName;
      final String chosenName=targetName;
      busy=true;long serial=owner;dialog.primary().setEnabled(false);
      error.setTextColor(appleSecondary());error.setText("正在导入环境…");error.setVisibility(View.VISIBLE);dialog.resize();
      worker.execute(()->{
        int slot=-1;String issue="";
        try{
          if(!active(serial))return;
          slot=EnvironmentBundleManager.importIntoNewSlot(this,bundle,chosenName);
        }catch(Exception failure){
          issue=failure.getMessage()==null?"导入未完成，现有环境未改变":failure.getMessage();
        }
        int createdSlot=slot;String problem=issue;
        runOnUiThread(()->{
          if(!active(serial))return;
          busy=false;
          if(createdSlot<0){
            if(dialog.isShowing()){
              dialog.primary().setEnabled(true);error.setTextColor(appleRedText());error.setText(problem);
              error.setVisibility(View.VISIBLE);ReferenceUi.hapticReject(dialog.root);dialog.resize();
            }else message(problem);
            return;
          }
          ReferenceUi.hapticConfirm(dialog.root);
          dialog.dismiss();
          message("已成功导入至「"+chosenName+"」（槽位 "+(createdSlot+1)+"），可前往环境列表一键打开！");
        });
      });
    });
    styleGrayButton((Button)dialog.footer.getChildAt(0));
    stylePrimary(dialog.primary());
    dialog.show();
  }
  void preview(EnvironmentConfigBackup.Config config){
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(this,"恢复预览");
    styleAppleSheet(dialog);
    dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    LinearLayout summary=DesignUi.column(this);
    summary.setBackground(sheetGroupCard());
    summary.setPadding(dp(16),dp(4),dp(16),dp(4));
    detailRow(summary,"环境名称",config.name).setTextIsSelectable(true);
    detailRow(summary,"网页显示方式",BrowserDisplay.label(config.browser.desktop())).setTextIsSelectable(true);
    LinearLayout.LayoutParams summaryParams=new LinearLayout.LayoutParams(-1,-2);
    summaryParams.topMargin=dp(4);
    dialog.body.addView(summary,summaryParams);
    java.util.concurrent.atomic.AtomicBoolean visible=new java.util.concurrent.atomic.AtomicBoolean(true);dialog.setOnDismissListener(d->visible.set(false));
    LinearLayout guarantee=ReferenceUi.modalBanner(this,"shield","将创建新环境，现有环境不会被覆盖。","创建后，请配置网络、核验固定出口并登录。如中途离开，请先在环境列表确认结果，再决定是否重试。",true);
    LinearLayout.LayoutParams gParams=new LinearLayout.LayoutParams(-1,-2);
    gParams.topMargin=dp(12);
    dialog.body.addView(guarantee,gParams);
    TextView error=ReferenceUi.modalErrorBanner(dialog.body);
    dialog.buttons("取消",dialog::dismiss,"创建新环境",()->{
      if(busy)return;busy=true;long serial=owner;dialog.primary().setEnabled(false);error.setTextColor(appleSecondary());error.setText("正在创建新环境…");error.setVisibility(View.VISIBLE);dialog.resize();
      worker.execute(()->{EnvironmentSpec.Identity restored=null;String issue="";try{if(!active(serial))return;JSONArray rows=ProfileCatalog.get(this).list();int slot=-1;for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(row!=null&&!row.optBoolean("created")&&!row.optBoolean("deleting")&&!row.optBoolean("resetting")){slot=row.optInt("slot",-1);break;}}if(slot<0)throw new IOException("没有可用的环境槽位；现有环境未改变");if(!active(serial))return;restored=EnvironmentConfigTransfer.restore(this,slot,config,()->active(serial)&&visible.get());}catch(Exception failure){issue="恢复结果尚未确认，现有环境未被覆盖。请先查看环境列表，再决定是否重试。";}
        EnvironmentSpec.Identity completed=restored;String problem=issue;runOnUiThread(()->{if(!active(serial))return;busy=false;if(completed==null){if(dialog.isShowing()){dialog.primary().setEnabled(true);error.setTextColor(appleRedText());error.setText(problem);error.setVisibility(View.VISIBLE);ReferenceUi.hapticReject(dialog.root);dialog.resize();}else message(problem);return;}ReferenceUi.hapticConfirm(dialog.root);dialog.dismiss();message("新环境已创建，尚未联网。请前往环境列表重新配置网络并登录。");});
      });
    });
    styleGrayButton((Button)dialog.footer.getChildAt(0));
    stylePrimary(dialog.primary());
    dialog.show();
  }
  void clearPending(){if(pending!=null){Arrays.fill(pending,(byte)0);pending=null;}}
  void clearPendingExport(){if(pendingExport!=null){Arrays.fill(pendingExport,(byte)0);pendingExport=null;}}
  @Override protected void onDestroy(){owner++;pendingSheet=null;clearPending();clearPendingExport();worker.shutdown();super.onDestroy();}
}
