package local.pocketchat;

import android.app.*;import android.content.*;import android.net.Uri;import android.os.Bundle;import android.text.Editable;import android.text.TextWatcher;import android.view.*;import android.widget.*;
import org.json.*;import java.io.*;import java.nio.charset.StandardCharsets;

/** Preview first. Import mutates only the network library; application remains explicit. */
public final class NetworkImportActivity extends ThemedActivity {
  static final int PICK=780;
  FrameLayout host;NetworkWorkspaceUi workspace;ReferenceUi.Modal current;
  @Override public void onCreate(Bundle state){
    super.onCreate(state);
    if(android.os.Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
    DesignUi.chrome(this);
    LinearLayout root=DesignUi.column(this);
    root.setBackgroundColor(ReferenceUi.canvasBg());
    ReferenceUi.insets(this,root,null);
    FrameLayout heading=ReferenceUi.horologyHeader(this,"导入网络","离线预览配置，确认后再应用",this::finish,null);
    root.addView(heading,new LinearLayout.LayoutParams(-1,-2));
    host=new FrameLayout(this);
    root.addView(host,new LinearLayout.LayoutParams(-1,0,1));
    setContentView(root);
    workspace=new NetworkWorkspaceUi(this,host);
    Intent intent=getIntent();Uri uri=null;
    if(Intent.ACTION_VIEW.equals(intent.getAction()))uri=intent.getData();
    else if(Intent.ACTION_SEND.equals(intent.getAction())){try{uri=intent.getParcelableExtra(Intent.EXTRA_STREAM);}catch(Exception ignored){}}
    if(uri!=null)read(uri);
    else if(Intent.ACTION_SEND.equals(intent.getAction())&&intent.hasExtra(Intent.EXTRA_TEXT)){CharSequence text=intent.getCharSequenceExtra(Intent.EXTRA_TEXT);parse(text==null?"":text.toString());}
    else menu();
  }
  @Override protected void onDestroy(){if(workspace!=null)workspace.close();super.onDestroy();}
  void menu(){
    ReferenceUi.Modal d=new ReferenceUi.Modal(this,"导入网络").asSheet();current=d;d.cancel=this::finish;
    d.body.addView(ReferenceUi.modalInfo(this,"shield","先预览配置或订阅","打开 .pocketnet 文件，或粘贴分享配置、HTTP/HTTPS 订阅链接。"),new LinearLayout.LayoutParams(-1,-2));
    LinearLayout card=ReferenceUi.modalGroup(this);
    TextView err=ReferenceUi.modalErrorBanner(d.body);
    ReferenceUi.modalRowAction(card,"file","选择分享文件",false,()->{
      try{Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");startActivityForResult(intent,PICK);}
      catch(ActivityNotFoundException e){ReferenceUi.fieldError(null,err,"此设备没有文件选择器，请粘贴配置或订阅链接导入。");ReferenceUi.hapticReject(d.root);d.resize();}
    });
    ReferenceUi.modalRowAction(card,"clipboard","粘贴配置或订阅链接",false,()->{d.dismiss();paste();});
    LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.topMargin=DesignUi.dp(this,10);
    d.body.addView(card,1,cp);
    d.show();
  }
  void paste(){
    ReferenceUi.Modal d=new ReferenceUi.Modal(this,"粘贴配置或订阅链接");current=d;
    d.cancel=()->{d.dismiss();menu();};
    LinearLayout card=ReferenceUi.modalGroup(this);
    EditText input=ReferenceUi.mono(ReferenceUi.modalInput(card,"分享配置或订阅链接","","粘贴 .pocketnet 配置或 http(s):// 订阅地址",true));
    input.setSingleLine(false);input.setMinLines(4);input.setMaxLines(7);input.setGravity(Gravity.TOP|Gravity.START);
    d.body.addView(card,new LinearLayout.LayoutParams(-1,-2));
    TextView err=ReferenceUi.modalErrorBanner(d.body);
    input.addTextChangedListener(new TextWatcher(){
      @Override public void beforeTextChanged(CharSequence s,int st,int c,int a){}
      @Override public void onTextChanged(CharSequence s,int st,int b,int c){}
      @Override public void afterTextChanged(Editable s){if(err.getVisibility()==View.VISIBLE){ReferenceUi.fieldError(input,err,null);d.resize();}}
    });
    d.buttons("取消",d.cancel,"预览",()->{
      String text=input.getText().toString();
      if(text.trim().isEmpty()){ReferenceUi.fieldError(input,err,"请先粘贴分享配置文本或订阅链接。");d.resize();return;}
      ReferenceUi.hapticClick(d.root);d.dismiss();parse(text);
    });
    d.show();
  }
  @Override protected void onActivityResult(int req,int result,Intent data){super.onActivityResult(req,result,data);if(req==PICK&&result==RESULT_OK&&data!=null&&data.getData()!=null){if(current!=null)current.dismiss();read(data.getData());}}
  void read(Uri uri){loading();NetworkWorkspaceUi.libraryWork(()->{try{
    if(!"content".equals(uri.getScheme())||uri.getAuthority()==null||uri.getAuthority().startsWith(getPackageName()+".")&&!uri.getAuthority().equals(getPackageName()+".network-shares"))throw NetworkShareCodec.invalid();
    String text;try(InputStream in=getContentResolver().openInputStream(uri)){if(in==null)throw NetworkShareCodec.invalid();byte[] bytes=J.read(in,NetworkShareCodec.LIMIT);text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString();}
    parseWorker(text);
  }catch(Exception e){runOnUiThread(this::invalid);}});}
  void loading(){
    if(current!=null)current.dismiss();
    current=new ReferenceUi.Modal(this,"读取分享配置").hideClose();current.cancel=this::finish;
    current.body.addView(DesignUi.modalProgress(this,"正在读取分享配置","检查配置格式，准备离线预览。"),new LinearLayout.LayoutParams(-1,-2));
    current.buttons("取消",this::finish,"",()->{});current.show();
  }
  void parse(String text){loading();NetworkWorkspaceUi.libraryWork(()->parseWorker(text));}
  void parseWorker(String text){try{String cleaned=NetworkRoutePolicy.stripNoise(text);String input=text;if(!cleaned.startsWith("{")){String extracted=NetworkRoutePolicy.extractSingleSubscriptionUrl(text);if(!extracted.isEmpty())input=extracted;}NetworkShareCodec.Bundle bundle=NetworkShareCodec.decode(input);runOnUiThread(()->{if(!isFinishing()&&!isDestroyed()){current.dismiss();preview(bundle);}});}catch(Exception e){runOnUiThread(this::invalid);}}
  void invalid(){
    if(isFinishing()||isDestroyed())return;
    if(current!=null)current.dismiss();
    ReferenceUi.Modal d=new ReferenceUi.Modal(this,"无法导入");current=d;d.cancel=this::finish;
    d.body.addView(ReferenceUi.modalWarning(this,"info","配置或链接无法读取","文件不可读取、配置不完整或地址格式不支持。请检查 .pocketnet 分享文件，或粘贴完整的 HTTP/HTTPS 订阅链接。"),new LinearLayout.LayoutParams(-1,-2));
    d.buttons("关闭",this::finish,"重新选择",()->{d.dismiss();menu();});d.show();
  }
  void preview(NetworkShareCodec.Bundle bundle){
    ReferenceUi.Modal d=new ReferenceUi.Modal(this,"导入预览");current=d;d.cancel=this::finish;
    String entrySpec=!bundle.subscriptionUrl.isEmpty()?"入口订阅":bundle.entry!=null?"单入口节点":"无入口";
    String exitSpec=bundle.exit!=null?"1 个出口":"可选（可仅用入口）";
    LinearLayout summaryCard=ReferenceUi.modalGroup(this);
    LinearLayout spec=ReferenceUi.specStrip(this,new String[][]{{"入口类型",entrySpec},{"固定出口",exitSpec},{"生效方式","需手动应用"}});
    LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,-2);sp.setMargins(DesignUi.dp(this,12),DesignUi.dp(this,12),DesignUi.dp(this,12),DesignUi.dp(this,2));
    summaryCard.addView(spec,sp);
    ReferenceUi.modalFieldRow(summaryCard,"配置名称",bundle.name,false);
    ReferenceUi.modalFieldRow(summaryCard,"包含内容",bundle.summary(),false);
    d.body.addView(summaryCard,new LinearLayout.LayoutParams(-1,-2));

    if(!bundle.subscriptionUrl.isEmpty()){
      LinearLayout subNote=ReferenceUi.modalInfo(this,"globe","订阅来源将保留","确认导入后会读取入口订阅，保留原地址及全部可用节点，后续可随时刷新。");
      LinearLayout.LayoutParams snp=new LinearLayout.LayoutParams(-1,-2);snp.topMargin=DesignUi.dp(this,10);
      d.body.addView(subNote,snp);
    }

    LinearLayout safe=bundle.exit!=null
        ?ReferenceUi.modalBanner(this,"shield","固定出口需重新核验","保存到网络库后，可为指定环境应用这条线路。",true)
        :ReferenceUi.modalBanner(this,"shield","单入口即可直接启用","保存到网络库后，可直接以单入口模式应用，也可再搭配固定出口使用。",true);
    LinearLayout.LayoutParams sfp=new LinearLayout.LayoutParams(-1,-2);sfp.topMargin=DesignUi.dp(this,10);
    d.body.addView(safe,sfp);

    TextView status=ReferenceUi.crisp(ReferenceUi.workspaceText(this,"",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));
    status.setPadding(DesignUi.dp(this,4),DesignUi.dp(this,8),DesignUi.dp(this,4),0);
    status.setVisibility(View.GONE);
    d.body.addView(status,new LinearLayout.LayoutParams(-1,-2));
    TextView error=ReferenceUi.modalErrorBanner(d.body);
    final boolean[] busy={false};

    LinearLayout actCard=ReferenceUi.modalGroup(this);
    ReferenceUi.modalRowAction(actCard,"window","导入并选择环境",false,()->{if(busy[0])return;busy[0]=true;save(bundle,d,status,error,true,()->busy[0]=false);});
    LinearLayout.LayoutParams acp=new LinearLayout.LayoutParams(-1,-2);acp.topMargin=DesignUi.dp(this,10);
    d.body.addView(actCard,acp);

    d.buttons("取消",this::finish,"只保存到网络库",()->{if(busy[0])return;busy[0]=true;save(bundle,d,status,error,false,()->busy[0]=false);});
    d.show();
  }
  void save(NetworkShareCodec.Bundle b,ReferenceUi.Modal d,TextView status,TextView error,boolean configure,Runnable retry){
    error.setVisibility(View.GONE);
    status.setText("正在检查节点…");status.setVisibility(View.VISIBLE);
    d.primary().setEnabled(false);d.resize();JSONObject[] records=new JSONObject[2];byte[][] payloads=new byte[2][];
    parseNode(b,0,records,payloads,d,status,error,configure,retry);
  }
  void parseNode(NetworkShareCodec.Bundle b,int i,JSONObject[] records,byte[][] payloads,ReferenceUi.Modal d,TextView status,TextView error,boolean configure,Runnable retry){
    if(isFinishing()||isDestroyed()||!d.isShowing())return;
    if(i==2){NetworkWorkspaceUi.libraryWork(()->{try{NetworkCatalog catalog=new NetworkCatalog(this);JSONObject ids=catalog.importLocalSources(records[0],payloads[0],records[1],payloads[1]);runOnUiThread(()->{if(isFinishing()||isDestroyed()||!d.isShowing())return;ReferenceUi.hapticConfirm(d.root);d.dismiss();if(configure)chooseEnvironment(ids);else finish();});}catch(Exception e){String reason=e instanceof IOException&&e.getMessage()!=null?e.getMessage():"";runOnUiThread(()->saveError(d,status,error,retry,reason));}});return;}
    if(i==0&&!b.subscriptionUrl.isEmpty()){
      status.setText("正在下载并解析入口订阅…");NativeNetwork.previewSubscription(this,NetworkCatalog.ENTRY,b.subscriptionUrl,null,(ok,message,names,details,bytes)->{
        if(isFinishing()||isDestroyed()||!d.isShowing())return;if(!ok||names==null||names.length()==0||details==null||details.length()!=names.length()||bytes==null){saveError(d,status,error,retry,message);return;}
        records[0]=J.obj("name",b.name,"sourceType","subscription","url",b.subscriptionUrl,"nodes",names,"nodeDetails",details);payloads[0]=bytes;parseNode(b,1,records,payloads,d,status,error,configure,retry);
      });return;
    }
    JSONObject node=i==0?b.entry:b.exit;if(node==null){parseNode(b,i+1,records,payloads,d,status,error,configure,retry);return;}
    byte[] raw=NetworkShareCodec.provider(node);NativeNetwork.previewSubscription(this,i==0?NetworkCatalog.ENTRY:NetworkCatalog.EXIT,"",raw,(ok,message,names,details,bytes)->{
      if(isFinishing()||isDestroyed()||!d.isShowing())return;if(!ok||names==null||names.length()!=1||details==null||details.length()!=1){saveError(d,status,error,retry,message);return;}
      records[i]=J.obj("name",node.optString("name"),"nodes",names,"nodeDetails",details);payloads[i]=raw;parseNode(b,i+1,records,payloads,d,status,error,configure,retry);
    });
  }
  void saveError(ReferenceUi.Modal d,TextView status,TextView error,Runnable retry){saveError(d,status,error,retry,"");}
  void saveError(ReferenceUi.Modal d,TextView status,TextView error,Runnable retry,String reason){
    if(isFinishing()||isDestroyed()||!d.isShowing())return;
    retry.run();status.setVisibility(View.GONE);
    String trimmedReason=reason==null?"":reason.trim();
    String safeReason=!trimmedReason.isEmpty()&&trimmedReason.length()<=160&&!trimmedReason.contains("://")&&!trimmedReason.contains("\n")&&!trimmedReason.contains("\r")
        ?trimmedReason
        :(!trimmedReason.isEmpty()?NetworkSubscriptionCatalogPolicy.displayError(trimmedReason,false):"订阅或节点未能导入。请检查配置后重试。");
    ReferenceUi.fieldError(null,error,safeReason);
    ReferenceUi.hapticReject(d.root);d.primary().setEnabled(true);d.resize();
  }
  void chooseEnvironment(JSONObject ids){
    ReferenceUi.Modal d=new ReferenceUi.Modal(this,"选择应用环境");current=d;d.cancel=this::finish;
    d.body.addView(ReferenceUi.modalInfo(this,"check","配置已保存到网络库","选择环境后仍需点击“保存并应用”；其他一端保留原选择。"),new LinearLayout.LayoutParams(-1,-2));
    LinearLayout listHost=DesignUi.column(this);
    LinearLayout.LayoutParams lhp=new LinearLayout.LayoutParams(-1,-2);lhp.topMargin=DesignUi.dp(this,10);
    d.body.addView(listHost,lhp);
    NetworkWorkspaceUi.libraryWork(()->{JSONArray windows=WindowNetworkState.windows(this);NetworkWorkspaceUi.readUiMetadata(this,windows);NetworkCatalog catalog=new NetworkCatalog(this);runOnUiThread(()->{
      if(isFinishing()||isDestroyed()||!d.isShowing())return;workspace.catalog=catalog;workspace.windows=windows;
      if(windows.length()==0){
        listHost.addView(ReferenceUi.modalEmpty(this,"window","暂时没有可用环境","请先创建环境，再从网络库选择这些节点。"),new LinearLayout.LayoutParams(-1,-2));
      }else{
        LinearLayout envCard=ReferenceUi.modalGroup(this);
        for(int i=0;i<windows.length();i++){JSONObject item=windows.optJSONObject(i);JSONObject row=item.optJSONObject("row");int slot=row.optInt("slot");
          ReferenceUi.modalRowAction(envCard,"window",Profiles.display(this,slot),false,()->{
            d.dismiss();workspace.show(0);NetworkWorkspaceUi.EditorSession editor=workspace.editInternal(item);if(editor==null)return;
            JSONObject entry=catalog.subscription(NetworkCatalog.ENTRY,ids.optString(NetworkCatalog.ENTRY)),exit=catalog.subscription(NetworkCatalog.EXIT,ids.optString(NetworkCatalog.EXIT));
            if(entry!=null){editor.draft.subscription(entry.optString("id"),catalog);if(NetworkCatalog.local(entry)){editor.draft.mode="manual";editor.draft.chooseEntry(NetworkSourceSelection.names(entry).get(0),catalog);}else{editor.draft.mode="latency";for(String name:NetworkSourceSelection.names(entry))editor.draft.allowEntry(name,true,catalog);}}
            if(exit!=null){String name=NetworkSourceSelection.names(exit).get(0);editor.draft.exitSubscription(exit.optString("id"),catalog);editor.draft.exitNode(NetworkSourceSelection.fingerprint(exit,name),name,catalog);}
            editor.refresh.run();
          });
        }
        listHost.addView(envCard,new LinearLayout.LayoutParams(-1,-2));
      }
      d.resize();
    });});
    d.buttons("稍后配置",this::finish,"",()->{});d.show();
  }
}
