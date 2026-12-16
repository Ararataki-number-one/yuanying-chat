package local.pocketchat;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.cefrium.CefriumBrowser;
import java.nio.charset.StandardCharsets;

/**
 * Owns browser user-action dialogs and workflows (address bar modal, tools sheet,
 * QR scanning, bundle export, desktop shortcut pinning, default browser prompt, and close confirmation).
 */
@SuppressWarnings("deprecation")
final class BrowserActionsUi {
  private final BrowserActivity a;
  private ReferenceUi.Modal addressDialog;
  private EditText addressEditor;

  BrowserActionsUi(BrowserActivity activity){
    this.a=activity;
  }

  boolean isAddressDialogShowing(){
    return addressDialog!=null&&addressDialog.isShowing();
  }

  void dismissAddressDialog(){
    if(addressDialog!=null){
      try{addressDialog.dismiss();}catch(RuntimeException ignored){}
      addressDialog=null;
      addressEditor=null;
    }
  }

  void toolsSheet(){
    final BrowserActivity.Tab curTab=a.selected;
    if(curTab==null||a.destroyed||a.isFinishing())return;
    final String curUrl=curTab.url==null?"":curTab.url;
    String safety=curUrl.startsWith("https://")?"HTTPS":"HTTP · 不安全";
    BrowserToolsUi sheet=new BrowserToolsUi(a,"独立 Chromium · "+safety);a.toolsPanel=sheet;
    sheet.panel.setOnDismissListener(ignored->{if(a.toolsPanel==sheet)a.toolsPanel=null;});
    CefriumBrowser current=a.web();
    boolean back=current!=null&&!current.isClosed()&&(curTab.canGoBack||current.canGoBack());
    boolean fwd=current!=null&&!current.isClosed()&&(curTab.canGoForward||current.canGoForward());
    sheet.navigation(back,()->a.history(-1),fwd,()->a.history(1),curTab.loading,a::reloadOrStop);
    boolean isBookmarked=a.library.bookmarked(curUrl);
    int curZoom=a.zoomPercent();
    sheet.action("scan","扫一扫","网址 / 2FA",false,this::openQrScanner);
    sheet.action("clipboard","复制网址",()->{
      if(curUrl.isEmpty())return;
      try{
        ClipboardManager cm=(ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE);
        if(cm!=null){cm.setPrimaryClip(ClipData.newPlainText("网址",curUrl));a.message("已复制网址");}
        else a.message("系统剪贴板暂不可用");
      }catch(RuntimeException ignored){a.message("系统剪贴板暂不可用");}
    });
    sheet.action("share","分享网址",this::share);
    sheet.action("search","页内查找",()->{
      if(a.destroyed||a.findBar==null||a.findText==null)return;
      ReferenceUi.animateSlideVisibility(a.findBar,true,-8f);
      a.findText.requestFocus();
      try{
        InputMethodManager imm=(InputMethodManager)a.getSystemService(Context.INPUT_METHOD_SERVICE);
        if(imm!=null)imm.showSoftInput(a.findText,InputMethodManager.SHOW_IMPLICIT);
      }catch(RuntimeException ignored){}
    });
    sheet.action("zoom","网页缩放",curZoom+"%",curZoom!=100,a::showZoomSheet);
    sheet.action("star",isBookmarked?"已收藏":"收藏此页",isBookmarked?"点按取消":"",isBookmarked,()->{
      if(curUrl.isEmpty())return;
      if(a.library.bookmarked(curUrl))a.library.remove("bookmarks",curUrl);else a.library.remember("bookmarks",curUrl,curTab.title,100);
      a.message(a.library.bookmarked(curUrl)?"已收藏此页":"已取消收藏");
    });
    sheet.action("file-pdf","导出 PDF",this::exportPagePdf);
    sheet.action("refresh","下拉刷新",a.pullToRefreshEnabled?"已开启":"已关闭",a.pullToRefreshEnabled,a::togglePullToRefresh);
    sheet.action("rotate","屏幕方向",BrowserOrientationPolicy.label(a.orientationMode),!BrowserOrientationPolicy.MODE_AUTO.equals(a.orientationMode),a::showOrientationSheet);
    sheet.action(curTab.desktop?"desktop":"phone","网页模式",curTab.desktop?"电脑版":"手机版",curTab.desktop,()->a.requestFingerprintDesktop(!curTab.desktop));
    sheet.action("lock","密码本/2FA","一键填充",false,a::showVaultSheet);
    sheet.action("shield","网站权限",a::sitePermissions);sheet.show();
  }

  void exportPagePdf(){
    BrowserActivity.Tab tab=a.selected;CefriumBrowser view=a.web();
    if(tab==null||view==null||view.isClosed()||a.files==null){a.message("请先打开网页后再导出 PDF");return;}
    String title=tab.title!=null&&!tab.title.isEmpty()?tab.title:BrowserActivity.safeTitle(view);
    a.files.exportPagePdf(view,title,tab.url,a.openedEnvironment);
  }

  void showBundleExport(){
    int slot=Profiles.slot(a);
    CefriumBrowser view=a.web();
    if(view==null||view.isClosed()){
      a.startActivity(new Intent(a,EnvironmentConfigBackupActivity.class)
          .putExtra(EnvironmentConfigBackupActivity.EXTRA_BUNDLE_SLOT,slot)
          .putExtra(EnvironmentConfigBackupActivity.EXTRA_BUNDLE_HAS_COOKIES,false));
      return;
    }
    a.showGestureHud("正在准备此环境 Cookie 与迁移包…");
    BrowserCookieUi.fetchAllCookies(a,view,entries->{
      if(a.destroyed)return;
      new Thread(()->{
        boolean hasCookies=false;
        if(entries!=null&&!entries.isEmpty()){
          try{
            new SecretStore(a).put(EnvironmentConfigBackupActivity.EXPORT_COOKIES_SLOT,
                BrowserCookieCodec.toJson(entries).getBytes(StandardCharsets.UTF_8));
            hasCookies=true;
          }catch(Exception ignored){}
        }
        final boolean staged=hasCookies;
        a.fingerprintMain.post(()->{
          if(a.destroyed)return;
          a.startActivity(new Intent(a,EnvironmentConfigBackupActivity.class)
              .putExtra(EnvironmentConfigBackupActivity.EXTRA_BUNDLE_SLOT,slot)
              .putExtra(EnvironmentConfigBackupActivity.EXTRA_BUNDLE_HAS_COOKIES,staged));
        });
      },"pcenv-stage-cookies").start();
    });
  }

  void pinCurrentEnvironmentShortcut(){
    int slot=Profiles.slot(a);
    if(!EnvironmentShortcutHelper.isPinSupported(a)){
      a.message("当前系统桌面暂不支持固定快捷方式");
      return;
    }
    boolean ok=EnvironmentShortcutHelper.pinEnvironmentShortcut(a,slot);
    a.showGestureHud(ok?"已向系统桌面请求添加「"+Profiles.display(a,slot)+"」快捷方式":"请检查系统桌面快捷方式权限");
  }

  void defaultBrowser(){
    try{
      if(Build.VERSION.SDK_INT>=29){
        android.app.role.RoleManager roles=a.getSystemService(android.app.role.RoleManager.class);
        if(roles!=null&&roles.isRoleAvailable(android.app.role.RoleManager.ROLE_BROWSER)){
          if(roles.isRoleHeld(android.app.role.RoleManager.ROLE_BROWSER)){a.message("当前已是系统默认浏览器");return;}
          a.startActivityForResult(roles.createRequestRoleIntent(android.app.role.RoleManager.ROLE_BROWSER),0x2800);
          return;
        }
      }
      a.startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
    }catch(ActivityNotFoundException unavailable){a.message("请在系统设置中选择默认浏览器");}
  }

  void openAddressDialog(){
    if(a.destroyed||a.isFinishing())return;
    if(addressDialog!=null&&addressDialog.isShowing()){
      if(addressEditor!=null){addressEditor.requestFocus();addressEditor.selectAll();}
      return;
    }
    String currentUrl=a.selected!=null&&a.selected.url!=null?a.selected.url:BrowserPreferences.home(a);
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(a,"打开网址").anchorTop(12);
    FrameLayout inputHost=new FrameLayout(a);
    EditText input=new EditText(a);
    NativeControls.prepare(input,true);
    input.setText(currentUrl);
    input.setHint("输入网址或搜索内容");
    input.setContentDescription("网址或搜索");
    input.setTextSize(15f);
    input.setTextColor(ReferenceUi.inkPrimary());
    input.setHintTextColor(ReferenceUi.secondaryInk());
    input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
    input.setSingleLine(true);
    input.setMinHeight(a.dp(48));
    input.setImeOptions(EditorInfo.IME_ACTION_GO|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
    input.setBackground(new ReferenceUi.FieldWell(a));
    Ui.Icon globe=new Ui.Icon("globe",ReferenceUi.secondaryInk());
    globe.setBounds(0,0,a.dp(17),a.dp(17));
    input.setCompoundDrawables(globe,null,null,null);
    input.setCompoundDrawablePadding(a.dp(9));
    input.setPadding(a.dp(13),a.dp(10),a.dp(currentUrl.isEmpty()?46:84),a.dp(10));
    inputHost.addView(input,new FrameLayout.LayoutParams(-1,-2));
    Button clearBtn=ReferenceUi.iconButton(a,"close","清空网址",()->{
      ReferenceUi.hapticTick(input);input.setText("");input.requestFocus();
    });
    clearBtn.setMinWidth(0);clearBtn.setMinimumWidth(0);clearBtn.setMinHeight(0);clearBtn.setMinimumHeight(0);
    clearBtn.setVisibility(currentUrl.isEmpty()?View.GONE:View.VISIBLE);
    ReferenceUi.attachPressScale(clearBtn,0.90f);
    FrameLayout.LayoutParams clrLp=new FrameLayout.LayoutParams(a.dp(40),a.dp(44),Gravity.END|Gravity.CENTER_VERTICAL);
    clrLp.setMarginEnd(a.dp(42));
    inputHost.addView(clearBtn,clrLp);
    Button scanBtn=ReferenceUi.iconButton(a,"scan","扫一扫识别网址或 2FA",()->{
      ReferenceUi.hapticTick(input);
      if(dialog.isShowing())dialog.dismiss();
      openQrScanner();
    });
    scanBtn.setMinWidth(0);scanBtn.setMinimumWidth(0);scanBtn.setMinHeight(0);scanBtn.setMinimumHeight(0);
    ReferenceUi.attachPressScale(scanBtn,0.90f);
    FrameLayout.LayoutParams scanLp=new FrameLayout.LayoutParams(a.dp(42),a.dp(44),Gravity.END|Gravity.CENTER_VERTICAL);
    scanLp.setMarginEnd(a.dp(2));
    inputHost.addView(scanBtn,scanLp);
    dialog.body.addView(inputHost,new LinearLayout.LayoutParams(-1,-2));

    TextView err=ReferenceUi.modalErrorBanner(dialog.body);
    input.addTextChangedListener(new TextWatcher(){
      @Override public void beforeTextChanged(CharSequence s,int st,int c,int cnt){}
      @Override public void onTextChanged(CharSequence s,int st,int b,int c){
        boolean empty=s==null||s.length()==0;
        clearBtn.setVisibility(empty?View.GONE:View.VISIBLE);
        input.setPadding(a.dp(13),a.dp(10),a.dp(empty?46:84),a.dp(10));
        if(err.getVisibility()==View.VISIBLE){ReferenceUi.fieldError(input,err,null);dialog.resize();}
      }
      @Override public void afterTextChanged(Editable e){}
    });

    BrowserSheetsUi.addQuickAddressChips(a,dialog.body,currentUrl,target->{
      if(dialog.isShowing())dialog.dismiss();
      a.go(target);
    },()->{
      if(dialog.isShowing())dialog.dismiss();
    });
    addressDialog=dialog;addressEditor=input;
    Runnable submit=()->{
      if(a.destroyed||a.isFinishing()||addressDialog!=dialog||!dialog.isShowing())return;
      try{
        String raw=input.getText().toString();
        String target=BrowserAddressPolicy.normalizeInput(raw.trim().isEmpty()?BrowserPreferences.home(a):raw);
        ReferenceUi.hapticConfirm(dialog.root);
        dialog.dismiss();
        a.go(target);
      }catch(IllegalArgumentException invalid){
        ReferenceUi.fieldError(input,err,invalid.getMessage());
        dialog.resize();
      }
    };
    dialog.buttons("主页",()->{input.setText(BrowserPreferences.home(a));submit.run();},"前往",submit);
    if(dialog.getWindow()!=null){
      dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
    }
    dialog.show();
    input.setImeOptions((input.getImeOptions()&~EditorInfo.IME_MASK_ACTION)|EditorInfo.IME_ACTION_GO|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
    final IBinder inputToken=input.getWindowToken();
    dialog.setOnDismissListener(ignored->{
      InputMethodManager imm=(InputMethodManager)a.getSystemService(Context.INPUT_METHOD_SERVICE);
      IBinder token=input.getWindowToken()!=null?input.getWindowToken():inputToken;
      if(imm!=null&&token!=null)imm.hideSoftInputFromWindow(token,0);
      if(addressDialog==dialog)addressDialog=null;
      if(addressEditor==input)addressEditor=null;
    });
    input.setOnEditorActionListener((v,action,event)->{
      if(action==EditorInfo.IME_ACTION_GO||event!=null&&event.getKeyCode()==KeyEvent.KEYCODE_ENTER&&event.getAction()==KeyEvent.ACTION_DOWN){
        submit.run();return true;
      }
      return false;
    });
    input.requestFocus();input.selectAll();
    input.post(()->{
      if(addressDialog==dialog&&dialog.isShowing()&&input.isFocused()){
        input.selectAll();
        InputMethodManager imm=(InputMethodManager)a.getSystemService(Context.INPUT_METHOD_SERVICE);
        if(imm!=null)imm.showSoftInput(input,InputMethodManager.SHOW_IMPLICIT);
      }
    });
  }

  void share(){
    String url=a.selected!=null?a.selected.url:null;
    if(a.destroyed||a.isFinishing()||url==null||url.isEmpty())return;
    try{a.startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,url),"分享网址"));}
    catch(ActivityNotFoundException|SecurityException missing){a.message("暂无可用的分享应用");}
  }

  void openQrScanner(){
    if(a.destroyed||a.isFinishing())return;
    dismissAddressDialog();
    try{a.startActivityForResult(new Intent(a,QrScanActivity.class),QrScanActivity.REQUEST_CODE);}
    catch(RuntimeException unavailable){a.message("扫一扫界面暂时无法打开");}
  }

  void handleQrScanResult(String raw){
    if(a.destroyed||a.isFinishing())return;
    QrScanPolicy.Result parsed=QrScanPolicy.classify(raw);
    if(parsed.kind==QrScanPolicy.Kind.EMPTY)return;
    if(parsed.kind==QrScanPolicy.Kind.URL){
      ReferenceUi.hapticConfirm(a.root);
      a.showGestureHud("已识别网址，正在打开");
      a.go(parsed.normalizedUrl);
      return;
    }
    ReferenceUi.hapticConfirm(a.root);
    BrowserSheetsUi.showQrResultSheet(a,parsed);
  }

  void confirmCloseBrowser(){
    if(a.destroyed||a.isFinishing())return;
    boolean downloading=a.files!=null&&a.files.hasActiveDownload();
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"关闭浏览器？").hideClose();
    d.body.addView(ReferenceUi.modalBanner(a,"info",downloading?"关闭将取消正在进行的下载":"将关闭全部标签页",
        "将关闭全部标签页，未保存的网页输入可能丢失。"+(downloading?"正在进行的下载会取消。":"")+"关闭后，此环境等待中的网络设置可以应用。",false),new LinearLayout.LayoutParams(-1,-2));
    d.buttons("继续浏览",d::dismiss,downloading?"关闭并取消下载":"关闭浏览器",()->{d.dismiss();a.leaveBrowser();});
    d.show();
  }
}
