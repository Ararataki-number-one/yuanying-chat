package local.pocketchat;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONObject;

public final class Wave3HotPathTest {
  private static void check(boolean ok) { if (!ok) throw new AssertionError(); }

  private static void surfaces(int count) {
    Set<Integer> live = new HashSet<>();
    for (int n=0; n<count*2; n++) {
      int selected = n%count;
      List<TabHibernationPolicy.Entry> entries = new ArrayList<>();
      for (int i=0; i<count; i++)
        entries.add(new TabHibernationPolicy.Entry(i,i==selected,live.contains(i),false,i));
      for (int limit : new int[]{3,2,1}) {
        if (limit<3 && n!=count*2-1) break;
        entries.clear();
        for (int i=0; i<count; i++)
          entries.add(new TabHibernationPolicy.Entry(i,i==selected,live.contains(i),false,i));
        live.removeAll(TabHibernationPolicy.selectForHibernation(entries,limit-(live.contains(selected)?0:1)));
        live.add(selected);
        check(live.size()<=limit && live.contains(selected));
      }
    }
  }

  private static void otp() {
    String seed="JBSWY3DPEHPK3PXP";
    int calls = 0;
    for (int row=0; row<100; row++) {
      long window=-1;
      TotpGenerator.Result result=null;
      for (int second=0; second<60; second++) {
        long now=second*1000L;
        if (window!=HotPathPolicy.window(now,30)) {
          window=HotPathPolicy.window(now,30);
          result=TotpGenerator.generate(seed,now);
          calls++;
        }
        check(result!=null && result.code.length()==6);
        check(HotPathPolicy.remaining(now,30)==30-second%30);
      }
    }
    check(calls==200);
    for(int period : new int[]{15,30,45,60,120}) {
      String uri="otpauth://totp/test?secret="+seed+"&algorithm=SHA256&digits=8&period="+period;
      for(long stamp : new long[]{29999,30000,59999,60000,120000,0,1600000000000L,15000}) {
        var result=TotpGenerator.generate(uri,stamp);
        check(result.code.length()==8 && result.remainingSec==HotPathPolicy.remaining(stamp,period));
        check(HotPathPolicy.window(stamp,period)==stamp/1000/period);
      }
    }
    System.out.println("TOTP 100 rows, aligned 60s: 6000 -> "+calls+" computations; period/rollback PASS");
  }

  private static void storage() throws Exception {
    Thread ui=Thread.currentThread();
    var cache=new HotPathPolicy.Cache<Integer>();
    AtomicInteger reads=new AtomicInteger();
    try {cache.load(ui,0,reads::incrementAndGet);throw new AssertionError();}
    catch(IllegalStateException expected){check(reads.get()==0);}
    ExecutorService workers=Executors.newFixedThreadPool(4);
    try {
      List<Future<Integer>> pending=new ArrayList<>();
      for(int i=0;i<100;i++)pending.add(workers.submit(()->cache.load(ui,1,reads::incrementAndGet)));
      for(var f:pending)check(f.get()==1);
      for(int i=0;i<100;i++)check(cache.peek(1,0)==1);
      check(reads.get()==1 && cache.peek(2,0)==0);
      check(workers.submit(()->cache.load(ui,2,reads::incrementAndGet)).get()==2);
    }finally{workers.shutdownNow();}
    System.out.println("Snapshot gate: 100 concurrent requests -> 1 load; main reads 0, 100 telemetry reads -> 0 reloads");
  }

  private static void plugins() throws Exception {
    Path root=Files.createTempDirectory("plugin-io");
    try{
      Path repo=Path.of(System.getProperty("pocketchat.repo.root","."));
      PluginStore store=new PluginStore(root.toFile());
      check(store.snapshot(true).installed.isEmpty());
      try(var files=Files.list(repo.resolve("plugins"))){
        for(Path p:files.filter(f->f.toString().endsWith(".pcplugin")).toList()){
          byte[] bytes=Files.readAllBytes(p);
          store.install(bytes,Sha256.hash(bytes),"test");
        }
      }
      PluginStore cold=new PluginStore(root.toFile());
      check(cold.snapshot(true).installed.size()==9 && cold.packageHashCount()==9);
      cold.setWorkspaceHeader("title","subtitle");
      check(cold.snapshot(false).installed.size()==9 && cold.packageHashCount()==9);
      try(var files=Files.list(root)){
        Path p=files.filter(f->f.toString().endsWith(".pcplugin")).findFirst().orElseThrow();
        byte[] bytes=Files.readAllBytes(p);
        bytes[bytes.length-1]^=1;
        Files.write(p,bytes);
        check(cold.snapshot(false).installed.size()!=9);
        check(cold.registryState()==PluginStore.RegistryState.CORRUPT);
      }
      System.out.println("Plugin full scan: 9 packages, 9 hashes, header change 0 rehashes, tamper rejected");
    }finally{
      try(var files=Files.list(root)){for(Path p:files.toList())Files.delete(p);}
      Files.delete(root);
    }
  }

  private static void downloads() {
    List<JSONObject> files=new ArrayList<>();
    for(int i=0;i<40;i++)files.add(J.obj("id","i"+i,"slot",i%8,"uri","content://fixture/"+i,"time",i,"state","saved"));
    DownloadCollection c=new DownloadCollection();
    c.addPage(files);c.addPage(files);
    check(c.size()==30 && c.contains(files.get(0)) && !c.contains(files.get(31)));
    for(int w : new int[]{1,88,4096,10000,65535,Integer.MAX_VALUE})for(int h:new int[]{1,100,1024,10000,Integer.MAX_VALUE}){
      long sample=HotPathPolicy.sample(w,h);
      long x=(w+sample-1)/sample,y=(h+sample-1)/sample;
      check(x<=512&&y<=512&&x*y<=65536);
    }
    check(HotPathPolicy.IMAGE_BYTES==4*1024*1024);
    System.out.println("Download selection 30/40, image sample 10000x100="+HotPathPolicy.sample(10000,100)+", 4MiB cap");
  }

  public static void main(String[] args)throws Exception {
    for(int n:new int[]{3,12,24,50}) surfaces(n);
    storage();plugins();otp();downloads();
    check((2000+HotPathPolicy.COOKIE_BATCH-1)/HotPathPolicy.COOKIE_BATCH==63);
    System.out.println("Wave3HotPathTest PASS 3/2/1 surfaces, 2000 cookies in 63 batches");
  }
}
