package local.pocketchat;

import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.widget.FrameLayout;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.json.*;

/** Preview first. Only explicit confirmation publishes to the encrypted network library. */
public final class NetworkImportActivity extends ThemedActivity {
  static final String SCAN="network.scan", EXIT="network.exit";
  private static final int PICK=780;
  private NetworkWorkspaceUi workspace;
  private NetworkImportComposeScreen screen;
  private SubscriptionTask operation;
  private int generation;
  private Proposal proposal;
  private JSONObject savedIds;

  @Override public void onCreate(Bundle state){
    super.onCreate(state);
    FrameLayout host=new FrameLayout(this);
    workspace=new NetworkWorkspaceUi(this,host);
    Intent intent=getIntent();
    screen=new NetworkImportComposeScreen(this,intent.getBooleanExtra(EXIT,false));
    host.addView(screen.view(),new FrameLayout.LayoutParams(-1,-1));
    setContentView(host);
    Uri uri=null;
    if(Intent.ACTION_VIEW.equals(intent.getAction()))uri=intent.getData();
    else if(Intent.ACTION_SEND.equals(intent.getAction())){
      try{uri=intent.getParcelableExtra(Intent.EXTRA_STREAM);}catch(RuntimeException ignored){}
    }
    if(uri!=null)read(uri);
    else if(Intent.ACTION_SEND.equals(intent.getAction())&&intent.hasExtra(Intent.EXTRA_TEXT)){
      CharSequence text=intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
      parse(text==null?"":text.toString());
    }else if(state==null&&intent.getBooleanExtra(SCAN,false))scan();
  }

  @Override protected void onDestroy(){
    generation++;
    if(operation!=null)operation.cancel();
    if(workspace!=null)workspace.close();
    super.onDestroy();
  }

  void reset(){
    generation++;
    if(operation!=null)operation.cancel();
    operation=null;proposal=null;savedIds=null;
    screen.reset();
  }

  void pick(){
    try{
      startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
          .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),PICK);
    }catch(ActivityNotFoundException unavailable){screen.error("设备没有文件选择器，请粘贴配置或订阅链接。");}
  }

  void scan(){
    try{startActivityForResult(new Intent(this,QrScanActivity.class),QrScanActivity.REQUEST_CODE);}
    catch(ActivityNotFoundException unavailable){screen.error("无法打开相机，请粘贴配置或订阅链接。");}
  }

  @Override protected void onActivityResult(int request,int result,Intent data){
    super.onActivityResult(request,result,data);
    if(result!=RESULT_OK||data==null)return;
    if(request==PICK&&data.getData()!=null)read(data.getData());
    if(request==QrScanActivity.REQUEST_CODE){
      String value=data.getStringExtra(QrScanActivity.EXTRA_RESULT);
      if(value!=null)parse(value);
    }
  }

  private <T> void run(String stage,int deadline,String status,SubscriptionTask.Work<T> work,
                       java.util.function.Consumer<T> done){
    int token=++generation;
    if(operation!=null)operation.cancel();
    screen.busy(status);
    operation=SubscriptionTask.start(stage,deadline,workspace.main::post,work,(value,message)->{
      if(!workspace.active()||token!=generation)return;
      operation=null;
      if(!message.isEmpty())screen.error(message);
      else done.accept(value);
    });
  }

  static final class Proposal {
    final NetworkShareCodec.Bundle bundle;
    final NativeNetwork.Preview local;
    final String role;
    Proposal(NetworkShareCodec.Bundle b,NativeNetwork.Preview p,String r){bundle=b;local=p;role=r;}
  }

  private void read(Uri uri){
    String role=screen.role();
    run("read",SubscriptionTask.REFRESH_MS,"正在读取文件…",task->{
      if(!"content".equals(uri.getScheme())||uri.getAuthority()==null||uri.getAuthority().startsWith(getPackageName()+".")&&!uri.getAuthority().equals(getPackageName()+".network-shares"))throw NetworkShareCodec.invalid();
      String text;
      android.os.CancellationSignal signal=new android.os.CancellationSignal();
      task.onCancel(signal::cancel);
      try(android.content.res.AssetFileDescriptor file=getContentResolver().openAssetFileDescriptor(uri,"r",signal)){
        if(file==null)throw NetworkShareCodec.invalid();
        try(InputStream in=file.createInputStream()){
          task.onCancel(()->{try{in.close();}catch(IOException ignored){}});
          task.check();
          byte[] bytes=J.read(in,SubscriptionFetchPolicy.MAX_BYTES);
          text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString();
        }
      }finally{task.onCancel(null);}
      task.stage("parse");
      return parseWorker(task,text,role);
    },this::preview);
  }

  void parse(String text){
    String role=screen.role();
    run("parse",SubscriptionTask.REFRESH_MS,"正在识别配置并检查节点…",
        task->parseWorker(task,text,role),this::preview);
  }

  private Proposal parseWorker(SubscriptionTask task,String text,String role)throws Exception{
    String raw=NetworkRoutePolicy.stripNoise(text);
    if(raw.isEmpty())throw new SubscriptionTask.Failure("[parse] 请先粘贴订阅链接、节点或分享配置。");
    // Do not treat an embedded HTTP health-check URL in a YAML provider as a subscription.
    if(NetworkImportInput.provider(raw)){
      NativeNetwork.Preview local=NativeNetwork.preview(task,this,role,"",raw.getBytes(StandardCharsets.UTF_8));
      return new Proposal(null,local,role);
    }
    String extracted=NetworkRoutePolicy.extractSingleSubscriptionUrl(raw);
    if(!extracted.isEmpty()&&raw.length()<=65536&&PocketRustCore.isNativeActive()){
      JSONArray urls=PocketRustCore.extractSubscriptionUrls(raw);
      if(urls!=null&&urls.length()>1)throw NetworkShareCodec.invalid();
    }
    return new Proposal(NetworkShareCodec.decode(extracted.isEmpty()?raw:extracted),null,role);
  }

  private void preview(Proposal result){
    proposal=result;
    screen.preview(result);
  }

  private static final class Imported {
    final JSONObject ids;
    final int entries,exits;
    Imported(JSONObject ids,JSONObject entry,JSONObject exit)throws JSONException{
      this.ids=ids;
      entries=entry==null?0:entry.getJSONArray("nodes").length();
      exits=exit==null?0:exit.getJSONArray("nodes").length();
    }
  }

  void save(boolean configure){
    Proposal p=proposal;
    if(p==null||operation!=null||savedIds!=null)return;
    NetworkShareCodec.Bundle b=p.bundle;
    int token=generation+1;
    String status=b!=null&&!b.subscriptionUrl.isEmpty()?"正在下载并解析入口订阅…":"正在核验节点…";
    run("parse",SubscriptionTask.IMPORT_MS,status,task->{
      if(p.local!=null){
        task.stage("save");
        NativeNetwork.Preview local=p.local;
        String name=NetworkWorkspaceUi.nodeName(local.names.getString(0));
        if(local.names.length()>1)name+=" 等 "+local.names.length()+" 个节点";
        JSONObject item=J.obj("sourceType","local","name",name,"nodes",local.names,"nodeDetails",local.details);
        JSONObject ids=NetworkWorkspaceUi.openCatalog(this,task).importLocalProvider(p.role,item,local.bytes);
        return NetworkCatalog.ENTRY.equals(p.role)?new Imported(ids,item,null):new Imported(ids,null,item);
      }
      JSONObject[] records=new JSONObject[2];
      byte[][] payloads=new byte[2][];
      for(int i=0;i<2;i++)parseNode(task,b,i,records,payloads,count->workspace.main.post(()->{
        if(workspace.active()&&token==generation&&operation!=null)screen.busy(getString(R.string.rust_subscription_preview,count));
      }));
      task.stage("save");
      JSONObject ids=NetworkWorkspaceUi.openCatalog(this,task).importLocalSources(records[0],payloads[0],records[1],payloads[1]);
      return new Imported(ids,records[0],records[1]);
    },result->{
      savedIds=result.ids;
      proposal=null;
      screen.saved(result.entries,result.exits);
      if(configure)chooseEnvironment();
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
  void chooseEnvironment(){
    if(savedIds==null||operation!=null)return;
    run("read",SubscriptionTask.LOCAL_MS,"正在读取环境…",task->NetworkWorkspaceUi.readLibrary(this,task),result->{
      if(!result.catalog.readError().isEmpty()){screen.error(result.catalog.readError());return;}
      workspace.catalog=result.catalog;workspace.windows=result.windows;
      screen.environments(result.windows);
    });
  }

  void configure(JSONObject item){
    if(savedIds==null||workspace.catalog==null)return;
    NetworkWorkspaceUi.EditorSession editor=workspace.editInternal(item);
    if(editor==null)return;
    NetworkCatalog catalog=workspace.catalog;
    JSONObject entry=catalog.subscription(NetworkCatalog.ENTRY,savedIds.optString(NetworkCatalog.ENTRY));
    JSONObject exit=catalog.subscription(NetworkCatalog.EXIT,savedIds.optString(NetworkCatalog.EXIT));
    if(entry!=null){
      editor.draft.subscription(entry.optString("id"),catalog);
      List<String> names=NetworkSourceSelection.names(entry);
      if(NetworkCatalog.local(entry)&&names.size()==1){
        editor.draft.mode="manual";editor.draft.chooseEntry(names.get(0),catalog);
      }else{
        editor.draft.mode="latency";editor.draft.replaceEntries(names,catalog);
      }
    }
    if(exit!=null){
      editor.draft.exitSubscription(exit.optString("id"),catalog);
      List<String> names=NetworkSourceSelection.names(exit);
      if(names.size()==1)editor.draft.exitNode(NetworkSourceSelection.fingerprint(exit,names.get(0)),names.get(0),catalog);
    }
    editor.refresh.run();
  }
}
