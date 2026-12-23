package local.pocketchat;

import android.app.*;import android.content.*;import android.net.Uri;import android.os.Bundle;import android.text.Editable;import android.text.TextWatcher;import android.view.*;import android.widget.*;
import org.json.*;import java.io.*;import java.nio.charset.StandardCharsets;

/** Preview first. Import mutates only the network library; application remains explicit. */
public final class NetworkImportActivity extends ThemedActivity {
  static final int PICK=780;
  FrameLayout host;NetworkWorkspaceUi workspace;ReferenceUi.Modal current;
  private SubscriptionTask operation;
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
  @Override protected void onDestroy(){
    if(operation!=null)operation.cancel();
    if(current!=null)current.dismiss();
    if(workspace!=null)workspace.close();
    super.onDestroy();
  }
  private void cancelImport(){
    if(operation!=null)operation.cancel();
    finish();
  }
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
      @Override public void afterTextChanged(Editable s){if(err.getVisibility()==View.VISIBLE){err.setVisibility(View.GONE);d.resize();}}
    });
    d.buttons("取消",d.cancel,"预览",()->{
      String text=input.getText().toString();
      if(text.trim().isEmpty()){ReferenceUi.fieldError(input,err,"请先粘贴分享配置文本或订阅链接。");d.resize();return;}
      ReferenceUi.hapticClick(d.root);d.dismiss();parse(text);
    });
    d.show();
  }
  @Override protected void onActivityResult(int req,int result,Intent data){super.onActivityResult(req,result,data);if(req==PICK&&result==RESULT_OK&&data!=null&&data.getData()!=null){if(current!=null)current.dismiss();read(data.getData());}}
  void read(Uri uri){loading("read",task->{
    if(!"content".equals(uri.getScheme())||uri.getAuthority()==null||uri.getAuthority().startsWith(getPackageName()+".")&&!uri.getAuthority().equals(getPackageName()+".network-shares"))throw NetworkShareCodec.invalid();
    String text;
    android.os.CancellationSignal signal=new android.os.CancellationSignal();
    task.onCancel(signal::cancel);
    try(android.content.res.AssetFileDescriptor file=getContentResolver().openAssetFileDescriptor(uri,"r",signal)){
      if(file==null)throw NetworkShareCodec.invalid();
      try(InputStream in=file.createInputStream()){
        task.onCancel(()->{try{in.close();}catch(IOException ignored){}});
        task.check();
        byte[] bytes=J.read(in,NetworkShareCodec.LIMIT);
        text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString();
      }
    }finally{task.onCancel(null);}
    task.stage("parse");
    return parseWorker(text);
  });}

  void parse(String text){loading("parse",task->parseWorker(text));}

  NetworkShareCodec.Bundle parseWorker(String text)throws Exception{
    String extracted=NetworkRoutePolicy.extractSingleSubscriptionUrl(text);
    if(!extracted.isEmpty() && text.length()<=65536 && PocketRustCore.isNativeActive()){
      JSONArray urls=PocketRustCore.extractSubscriptionUrls(text);
      if(urls!=null && urls.length()>1)throw NetworkShareCodec.invalid();
      if(urls!=null && urls.length()==1 && extracted.equals(urls.optString(0)))
        return NetworkShareCodec.decode(urls.optString(0));
    }
    return NetworkShareCodec.decode(extracted.isEmpty()?text:extracted);
  }

  void loading(String stage,SubscriptionTask.Work<NetworkShareCodec.Bundle> work){
    if(operation!=null)operation.cancel();
    if(current!=null)current.dismiss();
    ReferenceUi.Modal d=new ReferenceUi.Modal(this,"读取分享配置").hideClose();
    current=d;d.cancel=this::cancelImport;
    d.body.addView(DesignUi.modalProgress(this,"正在读取分享配置","检查配置格式，准备离线预览。"),new LinearLayout.LayoutParams(-1,-2));
    d.buttons("取消",d.cancel,"",()->{});d.show();
    operation=SubscriptionTask.start(stage,SubscriptionTask.LOCAL_MS,workspace.main::post,work,(bundle,error)->{
      if(!workspace.active()||current!=d)return;
      operation=null;
      d.dismiss();
      if(error.isEmpty())preview(bundle);
      else invalid(error);
    });
  }

  void invalid(String reason){
    ReferenceUi.Modal d=new ReferenceUi.Modal(this,"无法导入");current=d;d.cancel=this::finish;
    d.body.addView(ReferenceUi.modalWarning(this,"info","配置或链接无法读取",reason),new LinearLayout.LayoutParams(-1,-2));
    d.buttons("关闭",this::finish,"重新选择",()->{d.dismiss();menu();});d.show();
  }
  void preview(NetworkShareCodec.Bundle bundle){
    ReferenceUi.Modal d=new ReferenceUi.Modal(this,"导入预览");current=d;d.cancel=this::cancelImport;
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

    d.buttons("取消",d.cancel,"只保存到网络库",()->{if(busy[0])return;busy[0]=true;save(bundle,d,status,error,false,()->busy[0]=false);});
    d.show();
  }
  void save(NetworkShareCodec.Bundle b,ReferenceUi.Modal d,TextView status,TextView error,boolean configure,Runnable retry){
    error.setVisibility(View.GONE);
    status.setText(b.subscriptionUrl.isEmpty()?"正在检查节点…":"正在下载并解析入口订阅…");
    status.setVisibility(View.VISIBLE);
    d.primary().setEnabled(false);d.resize();
    operation=SubscriptionTask.start("parse",SubscriptionTask.IMPORT_MS,workspace.main::post,task->{
      JSONObject[] records=new JSONObject[2];
      byte[][] payloads=new byte[2][];
      for(int i=0;i<2;i++)parseNode(task,b,i,records,payloads,count->workspace.main.post(()->{
        if(workspace.active()&&current==d&&d.isShowing()&&status.getVisibility()==View.VISIBLE)
          status.setText(getString(R.string.rust_subscription_preview,count));
      }));
      task.stage("save");
      NetworkCatalog catalog=NetworkWorkspaceUi.openCatalog(this,task);
      return catalog.importLocalSources(records[0],payloads[0],records[1],payloads[1]);
    },(ids,reason)->{
      retry.run();
      if(!workspace.active()||current!=d||!d.isShowing())return;
      operation=null;
      status.setVisibility(View.GONE);
      d.primary().setEnabled(true);
      if(!reason.isEmpty()){
        ReferenceUi.fieldError(null,error,reason);
        ReferenceUi.hapticReject(d.root);d.resize();return;
      }
      d.dismiss();
      ReferenceUi.hapticConfirm(d.root);
      if(configure)chooseEnvironment(ids);else finish();
    });
  }

  void parseNode(SubscriptionTask task,NetworkShareCodec.Bundle b,int i,JSONObject[] records,byte[][] payloads,java.util.function.IntConsumer previewCount)throws Exception{
    task.stage("parse");
    boolean subscription=i==0&&!b.subscriptionUrl.isEmpty();
    JSONObject node=i==0?b.entry:b.exit;
    if(!subscription&&node==null)return;
    byte[] raw=subscription?null:NetworkShareCodec.provider(node);
    NativeNetwork.Preview result=NativeNetwork.preview(task,this,i==0?NetworkCatalog.ENTRY:NetworkCatalog.EXIT,
        subscription?b.subscriptionUrl:"",raw,subscription?previewCount:null);
    if(!subscription&&result.names.length()!=1)throw new SubscriptionTask.Failure("[parse] 分享节点数量不正确");
    records[i]=J.obj("name",subscription?b.name:node.optString("name"),"nodes",result.names,"nodeDetails",result.details);
    if(subscription)records[i].put("sourceType","subscription").put("url",b.subscriptionUrl);
    payloads[i]=result.bytes;
  }
  void chooseEnvironment(JSONObject ids){
    ReferenceUi.Modal d=new ReferenceUi.Modal(this,"选择应用环境");current=d;d.cancel=this::finish;
    d.body.addView(ReferenceUi.modalInfo(this,"check","配置已保存到网络库","选择环境后仍需点击“保存并应用”；其他一端保留原选择。"),new LinearLayout.LayoutParams(-1,-2));
    LinearLayout listHost=DesignUi.column(this);
    LinearLayout.LayoutParams lhp=new LinearLayout.LayoutParams(-1,-2);lhp.topMargin=DesignUi.dp(this,10);
    d.body.addView(listHost,lhp);
    listHost.addView(DesignUi.modalProgress(this,"正在读取环境…",""));
    d.cancel=this::cancelImport;
    d.buttons("稍后配置",d.cancel,"",()->{});d.show();
    operation=SubscriptionTask.start("read",SubscriptionTask.LOCAL_MS,workspace.main::post,
        task->NetworkWorkspaceUi.readLibrary(this,task),(result,reason)->{
      if(!workspace.active()||current!=d||!d.isShowing())return;
      operation=null;
      listHost.removeAllViews();
      if(!reason.isEmpty()||!result.catalog.readError().isEmpty()){
        String problem=reason.isEmpty()?result.catalog.readError():reason;
        listHost.addView(ReferenceUi.modalWarning(this,"info","环境暂时不可用",problem+"。配置已保存，可稍后到网络库应用。"));
        d.resize();return;
      }
      NetworkCatalog catalog=result.catalog;
      JSONArray windows=result.windows;
      workspace.catalog=catalog;workspace.windows=windows;
      if(windows.length()==0){
        listHost.addView(ReferenceUi.modalEmpty(this,"window","暂时没有可用环境","请先创建环境，再从网络库选择这些节点。"),new LinearLayout.LayoutParams(-1,-2));
      }else{
        LinearLayout envCard=ReferenceUi.modalGroup(this);
        for(int i=0;i<windows.length();i++){JSONObject item=windows.optJSONObject(i);JSONObject row=item.optJSONObject("row");int slot=row.optInt("slot");
          ReferenceUi.modalRowAction(envCard,"window",row.optString("name",slot==0?"默认环境":"环境 "+(slot+1)),false,()->{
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
    });
  }
}
