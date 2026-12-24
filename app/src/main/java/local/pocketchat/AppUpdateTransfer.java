package local.pocketchat;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.regex.*;
import org.json.JSONArray;
import org.json.JSONObject;

/** A release-bound resumable transfer. It never decides whether an APK is safe to install. */
final class AppUpdateTransfer {
  interface ConnectionFactory { HttpURLConnection open(String url)throws IOException;default void check()throws IOException{}default void released(HttpURLConnection connection){}default void finished(){} }
  interface Listener { void progress(long received,long total,long bytesPerSecond); }
  static final ConnectionFactory OFFICIAL=url->(HttpURLConnection)new URL(url).openConnection();
  static final class Request {
    final long code,bytes;final String sha,url;
    Request(long code,String sha,long bytes,String url){this.code=code;this.sha=sha;this.bytes=bytes;this.url=url;}
    String identity(){return code+":"+sha+":"+bytes;}
  }
  static final class Stopped extends IOException { Stopped(){super("下载已暂停，已保留下载进度");} }
  static final class InvalidResponse extends IOException { InvalidResponse(String message){super(message);} }
  private static final class ReuseFallback extends IOException { ReuseFallback(){super("fallback");} }
  final File part,meta,installedApk;final Request request;final ConnectionFactory factory;final Listener listener;
  volatile HttpURLConnection active;volatile boolean cancelled;String etag="";
  final Set<HttpURLConnection> connections=ConcurrentHashMap.newKeySet();
  static final long PARALLEL_MIN=8L*1024*1024;
  boolean parallel,reuse;final long[] durable=new long[2],progress=new long[2];
  long reuseSaved,reuseSeeded,reuseDurableOffset,reuseProgressOffset;
  long[] reuseStart,reuseEnd;int reuseIndex;
  long progressTime,progressBytes,progressSpeed;
  final Object progressLock=new Object();long notifiedBytes=-1;
  AppUpdateTransfer(File root,Request request,ConnectionFactory factory,Listener listener)throws IOException {
    this(root,request,factory,listener,null);
  }
  AppUpdateTransfer(File root,Request request,ConnectionFactory factory,Listener listener,File installedApk)throws IOException {
    this.request=request;this.factory=factory;this.listener=listener;this.installedApk=installedApk;
    if(!officialOrigin(request.url)||request.code<=0||request.bytes<=0||request.bytes>AppUpdatePolicy.MAX_APK||request.sha==null||!request.sha.matches("[a-f0-9]{64}"))throw new IOException("更新文件身份无效");
    if(!root.isDirectory()&&!root.mkdirs())throw new IOException("无法创建更新下载目录");
    String name="transfer-"+request.code+"-"+request.sha+"-"+request.bytes;
    part=new File(root,name+".part");meta=new File(root,name+".resume");load();
  }
  File partial(){return part;}
  synchronized long reusedBytes(){return reuse?reuseSaved:0;}
  synchronized long reuseCompletedMissing(){
    if(!reuse||reuseStart==null)return 0;
    long done=reuseProgressOffset;
    for(int i=0;i<reuseIndex&&i<reuseStart.length;i++)done+=reuseEnd[i]-reuseStart[i]+1;
    return done;
  }
  synchronized long received(){
    if(reuse)return reuseSeeded+reuseCompletedMissing();
    return parallel?progress[0]+progress[1]:part.isFile()?part.length():0;
  }
  static final java.util.concurrent.ExecutorService closers=java.util.concurrent.Executors.newCachedThreadPool(task->{Thread t=new Thread(task,"app-update-close");t.setDaemon(true);t.setPriority(Thread.MIN_PRIORITY);return t;});
  static void disconnectLater(HttpURLConnection connection){closers.execute(connection::disconnect);}
  void cancel(){cancelled=true;for(HttpURLConnection connection:connections)disconnectLater(connection);factory.finished();}
  synchronized void clear(){
    part.delete();new File(part.getPath()+".reuse").delete();meta.delete();new File(meta.getPath()+".tmp").delete();
    etag="";parallel=false;durable[0]=durable[1]=progress[0]=progress[1]=0;
    reuse=false;reuseSaved=reuseSeeded=reuseDurableOffset=reuseProgressOffset=0;reuseStart=reuseEnd=null;reuseIndex=0;
  }
  static long[][] parseRanges(String spec,long totalBytes){
    if(spec==null||spec.isEmpty())return new long[][]{new long[0],new long[0]};
    String[] tokens=spec.split(",",-1);
    if(tokens.length>256)return null;
    long[] starts=new long[tokens.length],ends=new long[tokens.length];
    long prevEnd=-1;
    for(int i=0;i<tokens.length;i++){
      int dash=tokens[i].indexOf('-');
      if(dash<=0||dash>=tokens[i].length()-1)return null;
      long s,e;
      try{s=Long.parseLong(tokens[i].substring(0,dash));e=Long.parseLong(tokens[i].substring(dash+1));}
      catch(NumberFormatException bad){return null;}
      if(s<0||e<s||e>=totalBytes||s<=prevEnd)return null;
      starts[i]=s;ends[i]=e;prevEnd=e;
    }
    return new long[][]{starts,ends};
  }
  static String formatRanges(long[] starts,long[] ends){
    if(starts==null||starts.length==0)return "";
    StringBuilder sb=new StringBuilder(starts.length*20);
    for(int i=0;i<starts.length;i++){
      if(i>0)sb.append(',');
      sb.append(starts[i]).append('-').append(ends[i]);
    }
    return sb.toString();
  }
  void load()throws IOException {
    boolean valid=false;
    if(meta.isFile())try(InputStream in=new FileInputStream(meta)){Properties p=new Properties();p.load(in);valid=request.identity().equals(p.getProperty("identity"));String saved=p.getProperty("etag","");if(strong(saved))etag=saved;
      if("reuse".equals(p.getProperty("mode",""))){
        reuse=true;
        reuseSaved=Long.parseLong(p.getProperty("reuseSaved","-1"));
        reuseSeeded=Long.parseLong(p.getProperty("reuseSeeded","-1"));
        reuseIndex=Integer.parseInt(p.getProperty("reuseIndex","-1"));
        reuseDurableOffset=reuseProgressOffset=Long.parseLong(p.getProperty("reuseOffset","-1"));
        long[][] parsed=parseRanges(p.getProperty("reuseRanges",""),request.bytes);
        if(parsed==null){valid=false;}else{
          reuseStart=parsed[0];reuseEnd=parsed[1];
          long missing=0;for(int i=0;i<reuseStart.length;i++)missing+=reuseEnd[i]-reuseStart[i]+1;
          boolean bounds=strong(etag)&&part.isFile()&&part.length()==request.bytes
              &&reuseSaved>=0&&reuseSaved<=reuseSeeded&&reuseSeeded+missing==request.bytes
              &&reuseIndex>=0&&reuseIndex<=reuseStart.length;
          if(bounds){
            if(reuseIndex==reuseStart.length)bounds=reuseDurableOffset==0;
            else bounds=reuseDurableOffset>=0&&reuseDurableOffset<=reuseEnd[reuseIndex]-reuseStart[reuseIndex]+1;
          }
          valid&=bounds;
        }
      }else{
        parallel="2".equals(p.getProperty("segments"));if(parallel){for(int i=0;i<2;i++)progress[i]=durable[i]=Long.parseLong(p.getProperty("durable"+i,"-1"));long split=request.bytes/2;valid&=strong(etag)&&durable[0]>=0&&durable[0]<=split&&durable[1]>=0&&durable[1]<=request.bytes-split&&part.isFile()&&part.length()>=Math.max(durable[0],durable[1]>0?split+durable[1]:0);}
      }
    }catch(IOException|IllegalArgumentException invalidCheckpoint){valid=false;}
    if(!valid||received()>request.bytes||part.length()>request.bytes){clear();saveMeta();}
  }
  synchronized void saveMeta()throws IOException {
    Properties p=new Properties();p.setProperty("identity",request.identity());p.setProperty("etag",etag);File temp=new File(meta.getPath()+".tmp");
    if(reuse){
      p.setProperty("mode","reuse");
      p.setProperty("reuseSaved",Long.toString(reuseSaved));
      p.setProperty("reuseSeeded",Long.toString(reuseSeeded));
      p.setProperty("reuseIndex",Integer.toString(reuseIndex));
      p.setProperty("reuseOffset",Long.toString(reuseDurableOffset));
      p.setProperty("reuseRanges",formatRanges(reuseStart,reuseEnd));
    }else if(parallel){p.setProperty("segments","2");for(int i=0;i<2;i++)p.setProperty("durable"+i,Long.toString(durable[i]));}
    try(FileOutputStream out=new FileOutputStream(temp)){p.store(out,"Release-bound update transfer");out.getFD().sync();}
    if(!temp.renameTo(meta)&&(!meta.delete()||!temp.renameTo(meta))){temp.delete();throw new IOException("无法保存下载进度，请检查存储空间");}
  }
  static boolean strong(String value){if(value==null||value.length()<2||value.charAt(0)!='"'||value.charAt(value.length()-1)!='"')return false;for(int i=1;i<value.length()-1;i++){char c=value.charAt(i);if(c=='"'||c<0x21||c==0x7f)return false;}return true;}
  static boolean officialOrigin(String url){
    if(url==null||!url.startsWith(AppUpdatePolicy.RELEASE_DOWNLOAD))return false;
    int separator=url.indexOf('/',AppUpdatePolicy.RELEASE_DOWNLOAD.length());
    if(separator<0)return false;
    Matcher release=AppUpdatePolicy.RELEASE_TAG.matcher(url.substring(AppUpdatePolicy.RELEASE_DOWNLOAD.length(),separator));
    if(!AppUpdatePolicy.validTag(release))return false;
    String candidate=release.group(2);
    return AppUpdatePolicy.asset(release.group(1),candidate==null?AppUpdatePolicy.versionChannel(release.group(1)):"candidate",
      candidate==null?0:Integer.parseInt(candidate)).equals(url);
  }
  static boolean trusted(String url,String origin){try{URI u=new URI(url);if(!"https".equals(u.getScheme())||u.getUserInfo()!=null||u.getFragment()!=null||u.getPort()!=-1&&u.getPort()!=443)return false;String host=u.getHost();return "github.com".equals(host)?url.equals(origin):("release-assets.githubusercontent.com".equals(host)||"objects.githubusercontent.com".equals(host))&&u.getRawPath()!=null&&u.getRawPath().startsWith("/github-production-release-asset");}catch(Exception e){return false;}}
  void checkStopped(BooleanSupplier stopped)throws IOException {if(cancelled||stopped.getAsBoolean()||Thread.currentThread().isInterrupted())throw new Stopped();factory.check();}
  HttpURLConnection connect(long offset,BooleanSupplier stopped)throws IOException {
    return connect(offset,-1,request.url,stopped);
  }
  void close(HttpURLConnection connection){if(connection==null)return;try{connection.disconnect();}finally{connections.remove(connection);factory.released(connection);if(active==connection)active=null;}}
  HttpURLConnection connect(long offset,long end,String target,BooleanSupplier stopped)throws IOException {
    return connect(offset,end,target,etag,stopped);
  }
  HttpURLConnection connect(long offset,long end,String target,String ifRange,BooleanSupplier stopped)throws IOException {
    String url=target;for(int redirects=0;redirects<5;redirects++){
      checkStopped(stopped);if(!trusted(url,request.url))throw new InvalidResponse("更新下载地址不受信任，已停止下载");
      HttpURLConnection connection=factory.open(url);connections.add(connection);active=connection;connection.setInstanceFollowRedirects(false);connection.setConnectTimeout(15000);connection.setReadTimeout(20000);connection.setUseCaches(false);connection.setRequestProperty("Accept-Encoding","identity");connection.setRequestProperty("User-Agent","PocketChat-update");
      if(offset>0||end>=0){connection.setRequestProperty("Range","bytes="+offset+"-"+(end>=0?end:""));if(ifRange!=null&&!ifRange.isEmpty())connection.setRequestProperty("If-Range",ifRange);}
      int code;try{checkStopped(stopped);code=connection.getResponseCode();checkStopped(stopped);}catch(IOException|RuntimeException error){close(connection);throw error;}
      if(code==301||code==302||code==303||code==307||code==308){String location=connection.getHeaderField("Location");close(connection);if(location==null)throw new InvalidResponse("更新服务器跳转异常");url=new URL(new URL(url),location).toString();continue;}
      return connection;
    }throw new InvalidResponse("更新服务器跳转次数过多");
  }
  static long number(String value)throws InvalidResponse {try{return Long.parseLong(value);}catch(Exception e){throw new InvalidResponse("更新服务器续传范围无效");}}
  void validateRange(HttpURLConnection connection,long start,long end,String validator)throws IOException {
    int code=connection.getResponseCode();if(code!=200&&code!=206)throw new IOException("更新下载暂不可用（"+code+"），已保留进度");
    String encoding=connection.getHeaderField("Content-Encoding");long length=connection.getContentLengthLong();
    if(connection.getResponseCode()!=206||!("bytes "+start+"-"+end+"/"+request.bytes).equals(connection.getHeaderField("Content-Range"))||length>=0&&length!=end-start+1||encoding!=null&&!encoding.isEmpty()&&!"identity".equalsIgnoreCase(encoding)||!validator.equals(connection.getHeaderField("ETag")))throw new InvalidResponse("更新服务器分段响应不一致，已停止下载");
  }
  private byte[] fetchProbeRange(long start,long end,String[] targetRef,String[] etagRef,BooleanSupplier stopped)throws IOException {
    long expectedLong=end-start+1;
    if(expectedLong<=0||expectedLong>ZipReuse.MAX_PROBE_BYTES)throw new ReuseFallback();
    int expected=(int)expectedLong;
    for(int attempt=0;attempt<2;attempt++){
      HttpURLConnection connection=null;
      try{
        connection=connect(start,end,targetRef[0],etagRef[0],stopped);
        int code=connection.getResponseCode();
        if((code==403||code==404||code==410)&&attempt==0&&!request.url.equals(targetRef[0])){
          targetRef[0]=request.url;
          continue;
        }
        if(code==200)throw new ReuseFallback();
        if(code!=206)throw new IOException("更新下载暂不可用（"+code+"），已保留进度");
        String validator=connection.getHeaderField("ETag");
        if(!strong(validator))throw new ReuseFallback();
        if(etagRef[0].isEmpty()){
          etagRef[0]=validator;
        }else if(!etagRef[0].equals(validator)){
          throw new ReuseFallback();
        }
        String encoding=connection.getHeaderField("Content-Encoding");
        long length=connection.getContentLengthLong();
        if(!("bytes "+start+"-"+end+"/"+request.bytes).equals(connection.getHeaderField("Content-Range"))
            ||length>=0&&length!=expectedLong
            ||encoding!=null&&!encoding.isEmpty()&&!"identity".equalsIgnoreCase(encoding)){
          throw new ReuseFallback();
        }
        targetRef[0]=connection.getURL().toString();
        byte[] data=new byte[expected];
        int pos=0;
        try(InputStream in=connection.getInputStream()){
          while(pos<expected){
            checkStopped(stopped);
            int read=in.read(data,pos,expected-pos);
            if(read<0)throw new EOFException("网络中断，已保留进度，连接恢复后继续下载");
            pos+=read;
          }
          if(in.read()!=-1)throw new ReuseFallback();
        }
        checkStopped(stopped);
        return data;
      }finally{close(connection);}
    }
    throw new ReuseFallback();
  }
  String prepareReuse(BooleanSupplier stopped)throws IOException {
    if(reuse||parallel||received()!=0||installedApk==null||!installedApk.isFile()||!installedApk.canRead()||request.bytes<PARALLEL_MIN)return null;
    String[] targetRef=new String[]{request.url};
    String[] etagRef=new String[]{""};
    ZipReuse.Plan plan;
    try{
      plan=ZipReuse.plan(installedApk,request.bytes,(start,end)->fetchProbeRange(start,end,targetRef,etagRef,stopped),stopped);
    }catch(ReuseFallback ignored){
      return null;
    }
    if(plan==null||!strong(etagRef[0]))return null;
    File stage=new File(part.getPath()+".reuse");
    stage.delete();
    boolean committed=false;
    try{
      long copied=0,lastNotify=0;
      try(RandomAccessFile src=new RandomAccessFile(installedApk,"r");RandomAccessFile out=new RandomAccessFile(stage,"rw")){
        out.setLength(request.bytes);
        byte[] buffer=new byte[65536];
        for(ZipReuse.CopySpan span:plan.copies){
          src.seek(span.srcOffset);
          out.seek(span.dstOffset);
          long remaining=span.length;
          while(remaining>0){
            checkStopped(stopped);
            int chunk=(int)Math.min(buffer.length,remaining);
            int read=src.read(buffer,0,chunk);
            if(read<=0)return null;
            out.write(buffer,0,read);
            remaining-=read;
            copied+=read;
            long now=System.nanoTime();
            if(listener!=null&&now-lastNotify>=250000000L){
              lastNotify=now;
              listener.progress(copied,request.bytes,0);
            }
          }
        }
        checkStopped(stopped);
        out.seek(plan.tailOffset);
        out.write(plan.tailBytes);
        out.getFD().sync();
      }catch(Stopped stop){throw stop;}catch(IOException localError){
        if(cancelled||stopped.getAsBoolean()||Thread.currentThread().isInterrupted())throw new Stopped();
        factory.check();
        return null;
      }
      checkStopped(stopped);
      synchronized(this){
        meta.delete();
        if(part.exists()&&!part.delete())throw new IOException("无法准备更新临时文件");
        if(!stage.renameTo(part))throw new IOException("无法提交本地复用数据");
        committed=true;
        etag=etagRef[0];
        reuse=true;
        reuseSaved=plan.reusedBytes;
        reuseSeeded=plan.seededBytes;
        reuseStart=plan.missingStart;
        reuseEnd=plan.missingEnd;
        reuseIndex=0;
        reuseDurableOffset=0;
        reuseProgressOffset=0;
        try{saveMeta();}catch(IOException error){clear();throw error;}
      }
      if(listener!=null)listener.progress(received(),request.bytes,0);
      return targetRef[0];
    }finally{if(!committed)stage.delete();}
  }
  void reuseRun(String initialTarget,BooleanSupplier stopped)throws IOException {
    String target=initialTarget==null||initialTarget.isEmpty()?request.url:initialTarget;
    long sampleTime=System.nanoTime(),sampleNet=0,netDone=0,speed=0;
    if(listener!=null)listener.progress(received(),request.bytes,0);
    for(;;){
      checkStopped(stopped);
      final int idx;final long start,end,rangeLen;long count;
      synchronized(this){
        if(!reuse||reuseStart==null||reuseIndex>=reuseStart.length)return;
        idx=reuseIndex;start=reuseStart[idx];end=reuseEnd[idx];rangeLen=end-start+1;count=reuseDurableOffset;
        if(count>=rangeLen){reuseIndex++;reuseDurableOffset=0;reuseProgressOffset=0;saveMeta();continue;}
      }
      HttpURLConnection connection=null;
      try{
        for(int attempt=0;attempt<2;attempt++){
          connection=connect(start+count,end,target,etag,stopped);
          int code=connection.getResponseCode();
          if((code==403||code==404||code==410)&&attempt==0&&!request.url.equals(target)){
            close(connection);connection=null;target=request.url;continue;
          }
          break;
        }
        validateRange(connection,start+count,end,etag);
        target=connection.getURL().toString();
        try(InputStream in=connection.getInputStream();RandomAccessFile out=new RandomAccessFile(part,"rw")){
          out.seek(start+count);
          byte[] buffer=new byte[65536];
          long lastSync=System.nanoTime();
          int read;
          try{
            while((read=in.read(buffer))!=-1){
              checkStopped(stopped);
              if(read==0)continue;
              if(read>rangeLen-count)throw new InvalidResponse("更新服务器返回的数据超出声明范围");
              out.write(buffer,0,read);
              count+=read;
              netDone+=read;
              synchronized(this){reuseProgressOffset=count;}
              long now=System.nanoTime();
              if(now-sampleTime>=500000000L){
                long next=(long)((netDone-sampleNet)*1000000000.0/(now-sampleTime));
                speed=speed==0?next:(speed*3+next)/4;
                sampleNet=netDone;
                sampleTime=now;
                if(listener!=null)listener.progress(received(),request.bytes,speed);
              }
              if(now-lastSync>=1000000000L){
                out.getFD().sync();
                synchronized(this){reuseDurableOffset=count;saveMeta();}
                lastSync=now;
              }
            }
          }finally{
            out.getFD().sync();
            synchronized(this){
              if(count==rangeLen){reuseIndex=idx+1;reuseDurableOffset=0;reuseProgressOffset=0;}
              else{reuseDurableOffset=count;reuseProgressOffset=count;}
              saveMeta();
            }
            if(listener!=null)listener.progress(received(),request.bytes,speed);
          }
        }
        checkStopped(stopped);
        if(count!=rangeLen)throw new EOFException("网络中断，已保留进度，连接恢复后继续下载");
      }catch(IOException error){
        if(cancelled||stopped.getAsBoolean()||Thread.currentThread().isInterrupted())throw new Stopped();
        factory.check();
        throw error;
      }finally{
        HttpURLConnection opened=active;
        close(connection);
        if(opened!=connection)close(opened);
      }
    }
  }
  boolean verifyPartialSha(BooleanSupplier stopped)throws IOException {
    checkStopped(stopped);
    try{
      AppUpdatePolicy.verifyExisting(part,request.bytes,request.sha,()->cancelled||stopped.getAsBoolean()||Thread.currentThread().isInterrupted());
      checkStopped(stopped);
      return true;
    }catch(IOException mismatch){
      if(cancelled||stopped.getAsBoolean()||Thread.currentThread().isInterrupted())throw new Stopped();
      factory.check();
      return false;
    }
  }
  String prepareParallel(BooleanSupplier stopped)throws IOException {
    if(!parallel&&request.bytes-received()<PARALLEL_MIN)return null;
    HttpURLConnection connection=null;
    try{
      connection=connect(0,0,request.url,stopped);int code=connection.getResponseCode();if(code!=200&&code!=206)throw new IOException("更新下载暂不可用（"+code+"），已保留进度");String validator=connection.getHeaderField("ETag");
      if(!parallel&&(connection.getResponseCode()==200||connection.getResponseCode()==206&&!strong(validator)))return null;
      if(!strong(validator)||!etag.isEmpty()&&!etag.equals(validator))throw new InvalidResponse("更新文件标识发生变化，已停止续传");
      validateRange(connection,0,0,validator);
      try(InputStream in=connection.getInputStream()){if(in.read()<0||in.read()!=-1)throw new InvalidResponse("更新服务器分段响应长度无效");}
      checkStopped(stopped);
      synchronized(this){if(!parallel){long have=received(),split=request.bytes/2;progress[0]=durable[0]=Math.min(have,split);progress[1]=durable[1]=Math.max(0,have-split);etag=validator;parallel=true;try{saveMeta();}catch(IOException error){parallel=false;throw error;}}}
      return connection.getURL().toString();
    }finally{close(connection);}
  }
  void segmentProgress(int segment,long bytes,boolean sync)throws IOException {
    long have,speed;boolean notify;
    synchronized(this){progress[segment]=bytes;if(sync){durable[segment]=bytes;saveMeta();}long now=System.nanoTime();have=received();notify=sync||now-progressTime>=500000000L;
      if(now-progressTime>=500000000L){long next=(long)((have-progressBytes)*1000000000.0/(now-progressTime));progressSpeed=progressSpeed==0?next:(progressSpeed*3+next)/4;progressTime=now;progressBytes=have;}speed=progressSpeed;}
    // Listener may acquire the manager lock. Never hold the transfer lock here.
    if(notify&&listener!=null)synchronized(progressLock){if(have>=notifiedBytes){notifiedBytes=have;listener.progress(have,request.bytes,speed);}}
  }
  void segment(int index,String target,BooleanSupplier stopped)throws IOException {
    long base=index==0?0:request.bytes/2,limit=index==0?request.bytes/2:request.bytes,count;
    synchronized(this){count=durable[index];}if(base+count>=limit)return;
    HttpURLConnection connection=null;
    try{
      connection=connect(base+count,limit-1,target,stopped);validateRange(connection,base+count,limit-1,etag);
      try(InputStream in=connection.getInputStream();RandomAccessFile out=new RandomAccessFile(part,"rw")){
        out.seek(base+count);byte[] buffer=new byte[65536];long lastSync=System.nanoTime();int read;
        try{while((read=in.read(buffer))!=-1){checkStopped(stopped);if(read==0)continue;if(read>limit-base-count)throw new InvalidResponse("更新服务器返回的数据超出声明范围");out.write(buffer,0,read);count+=read;long now=System.nanoTime();boolean sync=now-lastSync>=1000000000L;if(sync){out.getFD().sync();lastSync=now;}segmentProgress(index,count,sync);}}
        finally{out.getFD().sync();segmentProgress(index,count,true);}
      }
      checkStopped(stopped);if(base+count!=limit)throw new EOFException("网络中断，已保留分段进度");
    }finally{close(connection);}
  }
  void parallelRun(String target,BooleanSupplier stopped)throws IOException {
    AtomicBoolean abort=new AtomicBoolean();java.util.concurrent.atomic.AtomicReference<IOException> failure=new java.util.concurrent.atomic.AtomicReference<>();
    ExecutorService workers=Executors.newFixedThreadPool(2,r->{Thread t=new Thread(r,"app-update-range");t.setPriority(Thread.MIN_PRIORITY);return t;});
    CountDownLatch ended=new CountDownLatch(2);progressTime=System.nanoTime();progressBytes=received();
    for(int index=0;index<2;index++){final int segment=index;workers.execute(()->{try{segment(segment,target,()->abort.get()||stopped.getAsBoolean());}catch(Exception error){failure.compareAndSet(null,error instanceof IOException?(IOException)error:new IOException("分段下载失败",error));abort.set(true);for(HttpURLConnection c:connections)disconnectLater(c);}finally{ended.countDown();}});}
    workers.shutdown();boolean interrupted=false;
    for(;;)try{ended.await();break;}catch(InterruptedException stop){interrupted=true;abort.set(true);for(HttpURLConnection c:connections)disconnectLater(c);}
    if(interrupted){Thread.currentThread().interrupt();throw new Stopped();}checkStopped(stopped);if(failure.get()!=null)throw failure.get();
  }
  void run(BooleanSupplier stopped)throws IOException {try{
    checkStopped(stopped);
    if(received()==request.bytes){
      if(!reuse||verifyPartialSha(stopped))return;
      clear();synchronized(progressLock){notifiedBytes=-1;}saveMeta();
      if(listener!=null)listener.progress(0,request.bytes,0);
    }
    if(reuse){
      reuseRun(request.url,stopped);
      if(verifyPartialSha(stopped))return;
      clear();synchronized(progressLock){notifiedBytes=-1;}saveMeta();
      if(listener!=null)listener.progress(0,request.bytes,0);
    }else{
      String reuseTarget=prepareReuse(stopped);
      if(reuseTarget!=null){
        reuseRun(reuseTarget,stopped);
        if(verifyPartialSha(stopped))return;
        clear();synchronized(progressLock){notifiedBytes=-1;}saveMeta();
        if(listener!=null)listener.progress(0,request.bytes,0);
      }
    }
    String parallelTarget=prepareParallel(stopped);if(parallelTarget!=null){parallelRun(parallelTarget,stopped);return;}
    long sampleTime=System.nanoTime(),sampleBytes=received(),lastSync=sampleTime;long speed=0;
    if(listener!=null)listener.progress(received(),request.bytes,0);
    while(received()<request.bytes){
      checkStopped(stopped);long offset=received();HttpURLConnection connection=null;
      try{
        connection=connect(offset,stopped);int code=connection.getResponseCode();long expectedEnd=request.bytes-1;
        if(code==416){String range=connection.getHeaderField("Content-Range");if(offset==request.bytes&&("bytes */"+request.bytes).equals(range))return;throw new InvalidResponse("更新服务器拒绝续传范围，请重试");}
        if(code!=200&&code!=206)throw new IOException("更新下载暂不可用（"+code+"），已保留进度");
        String encoding=connection.getHeaderField("Content-Encoding");if(encoding!=null&&!encoding.isEmpty()&&!"identity".equalsIgnoreCase(encoding))throw new InvalidResponse("更新服务器使用了无法续传的压缩格式");
        long length=connection.getContentLengthLong();String responseEtag=connection.getHeaderField("ETag");
        if(code==206){
          Matcher range=Pattern.compile("bytes ([0-9]+)-([0-9]+)/([0-9]+)").matcher(String.valueOf(connection.getHeaderField("Content-Range")));
          if(!range.matches())throw new InvalidResponse("更新服务器续传范围无效");
          long start=number(range.group(1)),end=number(range.group(2)),total=number(range.group(3));
          if(start!=offset||total!=request.bytes||end<start||end>=total||length>=0&&length!=end-start+1)throw new InvalidResponse("更新服务器续传范围与下载进度不符");
          if(!etag.isEmpty()&&!etag.equals(responseEtag))throw new InvalidResponse("更新文件标识发生变化，已停止续传");
          expectedEnd=end;
        }else{
          if(connection.getHeaderField("Content-Range")!=null||length>=0&&length!=request.bytes)throw new InvalidResponse("更新服务器返回的文件大小不符");
          if(offset>0){try(FileOutputStream reset=new FileOutputStream(part)){reset.getFD().sync();}offset=0;sampleBytes=0;sampleTime=System.nanoTime();speed=0;}
          etag="";
        }
        if(strong(responseEtag))etag=responseEtag;saveMeta();
        long count=offset;
        try(InputStream in=connection.getInputStream();FileOutputStream out=new FileOutputStream(part,true)){
          byte[] buffer=new byte[65536];int read;
          try{while((read=in.read(buffer))!=-1){
            checkStopped(stopped);if(read==0)continue;if(read>expectedEnd+1-count)throw new InvalidResponse("更新服务器返回的数据超出声明范围");out.write(buffer,0,read);count+=read;
            long now=System.nanoTime();if(now-sampleTime>=500000000L){long next=(long)((count-sampleBytes)*1000000000.0/(now-sampleTime));speed=speed==0?next:(speed*3+next)/4;sampleBytes=count;sampleTime=now;if(listener!=null)listener.progress(count,request.bytes,speed);}
            if(now-lastSync>=1000000000L){out.getFD().sync();lastSync=now;}
          }}finally{out.getFD().sync();if(listener!=null)listener.progress(count,request.bytes,speed);}
        }
        checkStopped(stopped);if(count!=expectedEnd+1)throw new EOFException("网络中断，已保留进度，连接恢复后继续下载");
      }catch(IOException error){if(cancelled||stopped.getAsBoolean()||Thread.currentThread().isInterrupted())throw new Stopped();factory.check();throw error;}
      finally{HttpURLConnection opened=active;close(connection);if(opened!=connection)close(opened);}
    }
    checkStopped(stopped);
  }finally{factory.finished();}}

  /** Shared ZIP planner with local byte probes, release validation and a Java fallback. */
  static final class ZipReuse {
    static final long MIN_ENTRY_BYTES=256L*1024;
    static final long MIN_SAVED_BYTES=4L*1024*1024;
    static final int INITIAL_TAIL_BYTES=512*1024;
    static final int MAX_CD_BYTES=8*1024*1024;
    static final int MAX_PROBE_BYTES=MAX_CD_BYTES+65557;
    static final int FINGERPRINT_BYTES=64;
    static final int MAX_CANDIDATE_PROBES=64;
    static final int LFH_PREFETCH_EXTRA=256;
    interface RangeFetcher { byte[] fetch(long start,long end)throws IOException; }
    static final class Eocd {
      final long cdOffset,cdSize;
      Eocd(long cdOffset,long cdSize){this.cdOffset=cdOffset;this.cdSize=cdSize;}
    }
    static final class Entry {
      final String name;final int method,nameLen;final long crc,compSize,uncompSize,lfhOffset;long dataOffset=-1;
      Entry(String name,int method,int nameLen,long crc,long compSize,long uncompSize,long lfhOffset){
        this.name=name;this.method=method;this.nameLen=nameLen;this.crc=crc;this.compSize=compSize;this.uncompSize=uncompSize;this.lfhOffset=lfhOffset;
      }
    }
    static final class CopySpan {
      final long srcOffset,dstOffset,length;
      CopySpan(long srcOffset,long dstOffset,long length){this.srcOffset=srcOffset;this.dstOffset=dstOffset;this.length=length;}
    }
    static final class Plan {
      final List<CopySpan> copies;
      final long tailOffset,reusedBytes,seededBytes;
      final byte[] tailBytes;
      final long[] missingStart,missingEnd;
      Plan(List<CopySpan> copies,long tailOffset,byte[] tailBytes,long[] missingStart,long[] missingEnd,long reusedBytes,long seededBytes){
        this.copies=copies;this.tailOffset=tailOffset;this.tailBytes=tailBytes;
        this.missingStart=missingStart;this.missingEnd=missingEnd;
        this.reusedBytes=reusedBytes;this.seededBytes=seededBytes;
      }
    }
    static int u16(byte[] b,int o){return (b[o]&0xFF)|((b[o+1]&0xFF)<<8);}
    static long u32(byte[] b,int o){return (b[o]&0xFFL)|((b[o+1]&0xFFL)<<8)|((b[o+2]&0xFFL)<<16)|((b[o+3]&0xFFL)<<24);}
    static Eocd findEocd(byte[] tail,long tailOffset,long fileSize){
      if(tail==null||tail.length<22||tailOffset<0||tailOffset+tail.length!=fileSize)return null;
      int minPos=Math.max(0,tail.length-65557);
      for(int pos=tail.length-22;pos>=minPos;pos--){
        if(u32(tail,pos)!=0x06054B50L)continue;
        int commentLen=u16(tail,pos+20);
        if(pos+22+commentLen!=tail.length)continue;
        if(u16(tail,pos+4)!=0||u16(tail,pos+6)!=0)return null;
        int diskEntries=u16(tail,pos+8),totalEntries=u16(tail,pos+10);
        long cdSize=u32(tail,pos+12),cdOffset=u32(tail,pos+16);
        if(diskEntries==0xFFFF||totalEntries==0xFFFF||cdSize==0xFFFFFFFFL||cdOffset==0xFFFFFFFFL)return null;
        long eocdFileOffset=tailOffset+pos;
        if(cdSize<=0||cdSize>MAX_CD_BYTES||cdOffset<0||cdOffset+cdSize>eocdFileOffset)return null;
        return new Eocd(cdOffset,cdSize);
      }
      return null;
    }
    static Map<String,Entry> parseCd(byte[] cd,int offset,int length,long cdFileOffset){
      Map<String,Entry> entries=new HashMap<>();
      Set<String> ambiguous=new HashSet<>();
      int end=offset+length;
      if(cd==null||offset<0||length<=0||end>cd.length)return entries;
      int p=offset;
      while(p+46<=end){
        if(u32(cd,p)!=0x02014B50L)return Collections.emptyMap();
        int flags=u16(cd,p+8),method=u16(cd,p+10);
        long crc=u32(cd,p+16),compSize=u32(cd,p+20),uncompSize=u32(cd,p+24);
        int nLen=u16(cd,p+28),xLen=u16(cd,p+30),cLen=u16(cd,p+32);
        long lfhOffset=u32(cd,p+42);
        int next=p+46+nLen+xLen+cLen;
        if(next>end)return Collections.emptyMap();
        if((flags&1)==0&&(method==0||method==8)
            &&compSize!=0xFFFFFFFFL&&uncompSize!=0xFFFFFFFFL&&lfhOffset!=0xFFFFFFFFL
            &&compSize>=MIN_ENTRY_BYTES&&lfhOffset+30L+nLen+compSize<=cdFileOffset){
          String name=new String(cd,p+46,nLen,StandardCharsets.ISO_8859_1);
          if(ambiguous.contains(name)){
            // Skip duplicate names.
          }else if(entries.containsKey(name)){
            entries.remove(name);ambiguous.add(name);
          }else{
            entries.put(name,new Entry(name,method,nLen,crc,compSize,uncompSize,lfhOffset));
          }
        }
        p=next;
      }
      return p==end?entries:Collections.emptyMap();
    }
    static Map<String,Entry> scanLocal(File localApk){
      try(RandomAccessFile raf=new RandomAccessFile(localApk,"r")){
        long len=raf.length();
        if(len<22||len>AppUpdatePolicy.MAX_APK)return Collections.emptyMap();
        int tailLen=(int)Math.min(len,INITIAL_TAIL_BYTES);
        long tailOffset=len-tailLen;
        byte[] tail=new byte[tailLen];
        raf.seek(tailOffset);
        raf.readFully(tail);
        Eocd eocd=findEocd(tail,tailOffset,len);
        if(eocd==null)return Collections.emptyMap();
        byte[] cdBytes;int cdOff;
        if(eocd.cdOffset>=tailOffset){
          cdBytes=tail;cdOff=(int)(eocd.cdOffset-tailOffset);
        }else{
          cdBytes=new byte[(int)eocd.cdSize];cdOff=0;
          raf.seek(eocd.cdOffset);raf.readFully(cdBytes);
        }
        Map<String,Entry> entries=parseCd(cdBytes,cdOff,(int)eocd.cdSize,eocd.cdOffset);
        if(entries.isEmpty())return entries;
        byte[] lfh=new byte[30];
        Map<String,Entry> valid=new HashMap<>();
        for(Entry e:entries.values()){
          if(e.lfhOffset+30L>eocd.cdOffset)continue;
          raf.seek(e.lfhOffset);raf.readFully(lfh);
          if(u32(lfh,0)!=0x04034B50L)continue;
          long dataOff=e.lfhOffset+30L+u16(lfh,26)+u16(lfh,28);
          if(dataOff<e.lfhOffset+30L||dataOff+e.compSize>eocd.cdOffset)continue;
          e.dataOffset=dataOff;
          valid.put(e.name,e);
        }
        return valid;
      }catch(IOException ignored){return Collections.emptyMap();}
    }
    static boolean regionMatches(byte[] a,int aOff,byte[] b,int bOff,int len){
      if(a==null||b==null||aOff<0||bOff<0||aOff+len>a.length||bOff+len>b.length)return false;
      for(int i=0;i<len;i++)if(a[aOff+i]!=b[bOff+i])return false;
      return true;
    }
    static boolean readLocalSlice(RandomAccessFile raf,long offset,byte[] dst){
      try{raf.seek(offset);raf.readFully(dst);return true;}catch(IOException ignored){return false;}
    }
    // Keep the local offset and fingerprint checks even when the native metadata matches.
    static Set<String> nativeCandidates(File apk, Collection<Entry> remote) {
      if (!PocketRustCore.isNativeActive()) return null;
      JSONArray manifest = new JSONArray();
      for (Entry e : remote) {
        // parseCd uses Latin-1 as a reversible byte mapping. Rust compares raw UTF-8 names.
        String name = new String(e.name.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8);
        manifest.put(J.obj("name", name, "method", e.method, "crc32", e.crc,
            "compressedSize", e.compSize, "uncompressedSize", e.uncompSize));
      }
      JSONObject result = PocketRustCore.planZipReuse(apk.getAbsolutePath(), manifest.toString());
      JSONArray matches = result == null ? null : result.optJSONArray("reusable_names");
      if (matches == null || matches.length() != result.optInt("matched_count", -1)) return null;
      Set<String> names = new HashSet<>();
      for (int i = 0; i < matches.length(); i++) {
        names.add(new String(matches.optString(i).getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1));
      }
      return names;
    }

    // Ranges on the wire are inclusive. Only gaps preceding the already downloaded tail remain.
    static List<long[]> missingRanges(List<CopySpan> copies, long end) {
      if (PocketRustCore.isNativeActive()) {
        JSONArray completed = new JSONArray();
        for (CopySpan span : copies) completed.put(J.arr(span.dstOffset, span.dstOffset + span.length - 1));
        JSONArray plan = PocketRustCore.planDownloadRanges(end, end, completed.toString());
        if (plan != null && plan.length() <= copies.size() + 1) {
          List<long[]> ranges = new ArrayList<>();
          long cursor = 0;
          int copy = 0;
          // Require an exact partition. No overlap, missing bytes, or writes into seeded spans.
          for (int i = 0; i < plan.length(); i++) {
            while (copy < copies.size() && copies.get(copy).dstOffset == cursor) cursor += copies.get(copy++).length;
            JSONArray pair = plan.optJSONArray(i);
            if (pair == null || pair.length() != 2 || pair.optLong(0, -1) != cursor) break;
            long limit = copy < copies.size() ? copies.get(copy).dstOffset : end;
            if (cursor >= limit || pair.optLong(1, -1) != limit - 1) break;
            ranges.add(new long[]{cursor, limit - 1});
            cursor = limit;
          }
          while (copy < copies.size() && copies.get(copy).dstOffset == cursor) cursor += copies.get(copy++).length;
          if (ranges.size() == plan.length() && copy == copies.size() && cursor == end) return ranges;
        }
      }
      List<long[]> gaps = new ArrayList<>();
      long cursor = 0;
      for (CopySpan span : copies) {
        if (span.dstOffset > cursor) gaps.add(new long[]{cursor, span.dstOffset - 1});
        cursor = span.dstOffset + span.length;
      }
      if (cursor < end) gaps.add(new long[]{cursor, end - 1});
      return gaps;
    }
    static Plan plan(File localApk,long remoteSize,RangeFetcher fetcher,BooleanSupplier stopped)throws IOException {
      if(remoteSize<MIN_SAVED_BYTES||localApk==null||!localApk.isFile())return null;
      Map<String,Entry> localEntries=scanLocal(localApk);
      if(localEntries.isEmpty())return null;
      int initialTail=(int)Math.min(remoteSize,INITIAL_TAIL_BYTES);
      long tailOffset=remoteSize-initialTail;
      byte[] tail=fetcher.fetch(tailOffset,remoteSize-1);
      Eocd remoteEocd=findEocd(tail,tailOffset,remoteSize);
      if(remoteEocd==null)return null;
      if(remoteEocd.cdOffset<tailOffset){
        long totalTail=remoteSize-remoteEocd.cdOffset;
        if(totalTail<=0||totalTail>MAX_PROBE_BYTES)return null;
        byte[] prefix=fetcher.fetch(remoteEocd.cdOffset,tailOffset-1);
        byte[] combined=new byte[(int)totalTail];
        System.arraycopy(prefix,0,combined,0,prefix.length);
        System.arraycopy(tail,0,combined,prefix.length,tail.length);
        tail=combined;
        tailOffset=remoteEocd.cdOffset;
      }
      int cdStartInTail=(int)(remoteEocd.cdOffset-tailOffset);
      Map<String,Entry> remoteEntries=parseCd(tail,cdStartInTail,(int)remoteEocd.cdSize,remoteEocd.cdOffset);
      if(remoteEntries.isEmpty())return null;
      Set<String> reusable=nativeCandidates(localApk,remoteEntries.values());
      // An explicitly rejected archive falls back to a full verified download.
      if(reusable==null&&PocketRustCore.isNativeActive())return null;
      List<Entry[]> candidates=new ArrayList<>();
      long potential=0;
      for(Entry remote:remoteEntries.values()){
        if(reusable!=null&&!reusable.contains(remote.name))continue;
        Entry local=localEntries.get(remote.name);
        if(local!=null&&local.method==remote.method&&local.crc==remote.crc
            &&local.compSize==remote.compSize&&local.uncompSize==remote.uncompSize
            &&remote.lfhOffset<tailOffset){
          candidates.add(new Entry[]{local,remote});
          potential+=remote.compSize;
        }
      }
      if(potential<MIN_SAVED_BYTES)return null;
      candidates.sort((a,b)->Long.compare(b[1].compSize,a[1].compSize));
      if(candidates.size()>MAX_CANDIDATE_PROBES)candidates=candidates.subList(0,MAX_CANDIDATE_PROBES);
      List<CopySpan> verified=new ArrayList<>();
      byte[] localHead=new byte[FINGERPRINT_BYTES],localTail=new byte[FINGERPRINT_BYTES];
      RandomAccessFile localRaf;
      try{localRaf=new RandomAccessFile(localApk,"r");}catch(IOException ignored){return null;}
      try{
        for(Entry[] pair:candidates){
          if(stopped.getAsBoolean()||Thread.currentThread().isInterrupted())throw new Stopped();
          Entry local=pair[0],remote=pair[1];
          long probeEnd=Math.min(remoteEocd.cdOffset-1,remote.lfhOffset+30L+remote.nameLen+LFH_PREFETCH_EXTRA+FINGERPRINT_BYTES-1);
          if(probeEnd<remote.lfhOffset+29L)continue;
          byte[] hdr=fetcher.fetch(remote.lfhOffset,probeEnd);
          if(hdr.length<30||u32(hdr,0)!=0x04034B50L)continue;
          long remoteDataOff=remote.lfhOffset+30L+u16(hdr,26)+u16(hdr,28);
          long remoteDataEnd=remoteDataOff+remote.compSize;
          if(remoteDataOff<remote.lfhOffset+30L||remoteDataEnd>remoteEocd.cdOffset||remoteDataOff>=tailOffset)continue;
          if(!readLocalSlice(localRaf,local.dataOffset,localHead))continue;
          byte[] remoteHead;int remoteHeadOff;
          long headRel=remoteDataOff-remote.lfhOffset;
          if(headRel>=0&&headRel+FINGERPRINT_BYTES<=hdr.length){
            remoteHead=hdr;remoteHeadOff=(int)headRel;
          }else{
            remoteHead=fetcher.fetch(remoteDataOff,remoteDataOff+FINGERPRINT_BYTES-1);remoteHeadOff=0;
          }
          if(!regionMatches(localHead,0,remoteHead,remoteHeadOff,FINGERPRINT_BYTES))continue;
          if(!readLocalSlice(localRaf,local.dataOffset+local.compSize-FINGERPRINT_BYTES,localTail))continue;
          long tailFpStart=remoteDataEnd-FINGERPRINT_BYTES;
          byte[] remoteTailFp;int remoteTailOff;
          if(tailFpStart>=tailOffset){
            remoteTailFp=tail;remoteTailOff=(int)(tailFpStart-tailOffset);
          }else{
            remoteTailFp=fetcher.fetch(tailFpStart,remoteDataEnd-1);remoteTailOff=0;
          }
          if(!regionMatches(localTail,0,remoteTailFp,remoteTailOff,FINGERPRINT_BYTES))continue;
          verified.add(new CopySpan(local.dataOffset,remoteDataOff,remote.compSize));
        }
      }finally{try{localRaf.close();}catch(IOException ignored){}}
      if(verified.isEmpty())return null;
      verified.sort(Comparator.comparingLong(s->s.dstOffset));
      List<CopySpan> clipped=new ArrayList<>(verified.size());
      long prevEnd=0,reused=0;
      for(CopySpan span:verified){
        if(span.dstOffset<prevEnd)return null;
        long clippedEnd=Math.min(span.dstOffset+span.length,tailOffset);
        long clippedLen=clippedEnd-span.dstOffset;
        if(clippedLen>0){
          clipped.add(new CopySpan(span.srcOffset,span.dstOffset,clippedLen));
          reused+=clippedLen;
          prevEnd=clippedEnd;
        }
      }
      if(reused<MIN_SAVED_BYTES)return null;
      List<long[]> missing=missingRanges(clipped,tailOffset);
      long[] mStart=new long[missing.size()],mEnd=new long[missing.size()];
      for(int i=0;i<missing.size();i++){mStart[i]=missing.get(i)[0];mEnd[i]=missing.get(i)[1];}
      long seeded=reused+tail.length;
      return new Plan(clipped,tailOffset,tail,mStart,mEnd,reused,seeded);
    }
  }
}
