package local.pocketchat;
import java.io.IOException;
import android.app.Activity;import android.os.Build;import android.content.*;import android.database.*;import android.database.sqlite.*;import org.json.*;import java.util.*;
public final class DefaultEnvironmentHost{
 static final JSONArray checks=new JSONArray();static void check(String name,boolean pass){checks.put(J.obj("name",name,"pass",pass));}
 static ProfileCatalog setup(int selected,int...created){Profiles.lastActivity=-1;android.os.Build.VERSION.SDK_INT=35;ProfileCatalog c=new ProfileCatalog();ProfileCatalog.instance=c;Set<Integer> set=new HashSet<>();for(int n:created)set.add(n);for(int n=0;n<8;n++){Map<String,Object> row=new LinkedHashMap<>();for(String k:new String[]{"slot","created","pid","seen","connected","waiting","mode","opened","favorite","privacy","desktop","generation","deleting","resetting"})row.put(k,0);for(String k:new String[]{"name","draft","problem","page","group_name","notes","environment_id"})row.put(k,"");row.put("slot",n);row.put("created",set.contains(n)?1:0);row.put("generation",10+n);row.put("environment_id",UUID.nameUUIDFromBytes(("environment-"+n).getBytes()).toString());row.put("name","Environment "+n);c.db.rows.put(n,row);}c.db.settings.put("defaultSlot",String.valueOf(selected));return c;}
 static void baseline()throws Exception{ProfileCatalog c=setup(2,0,1,2);c.beginDelete(2);check("Deleting nonzero default durably reassigns remaining slot",AppSettings.defaultSlot(c.root)==0&&"0".equals(c.db.settings.get("defaultSlot")));c=setup(2,1,2);c.beginDelete(2);check("Deleted zero slot cannot be used as fallback for another deleted default",AppSettings.defaultSlot(c.root)==1);c=setup(5,5);boolean rejected=false;try{c.beginDelete(5);}catch(java.io.IOException expected){rejected=true;}check("Existing last-environment guard remains",rejected&&c.item(5).optBoolean("created"));}
 static void await(java.util.concurrent.CountDownLatch latch){try{if(!latch.await(5,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("thread gate timeout");}catch(InterruptedException error){throw new AssertionError(error);}}
 static void concurrency()throws Exception{
  final ProfileCatalog owner=setup(1,0,1);final EnvironmentSpec.Identity kept=owner.identity(0);java.util.concurrent.CountDownLatch updating=new java.util.concurrent.CountDownLatch(1),release=new java.util.concurrent.CountDownLatch(1),selecting=new java.util.concurrent.CountDownLatch(1);java.util.concurrent.atomic.AtomicReference<Throwable> error=new java.util.concurrent.atomic.AtomicReference<>();java.util.concurrent.atomic.AtomicBoolean selected=new java.util.concurrent.atomic.AtomicBoolean(true);
  owner.db.beforeUpdate=()->{updating.countDown();await(release);};owner.db.beforeBegin=()->{if(Thread.currentThread().getName().equals("select-deleting"))selecting.countDown();};
  Thread deletion=new Thread(()->{try{owner.beginDelete(1);}catch(Throwable e){error.set(e);}},"delete-default");deletion.start();await(updating);
  Thread selection=new Thread(()->{try{selected.set(AppSettings.defaultSlot(owner.root,1));}catch(Throwable e){error.set(e);}},"select-deleting");selection.start();await(selecting);release.countDown();deletion.join(5000);selection.join(5000);
  check("Concurrent default setter cannot reinstall the deleted slot",!deletion.isAlive()&&!selection.isAlive()&&error.get()==null&&!selected.get()&&AppSettings.defaultSlot(owner.root)==0&&owner.identity(0).equals(kept));
  final ProfileCatalog race=setup(0,0,1);java.util.concurrent.CountDownLatch go=new java.util.concurrent.CountDownLatch(1);java.util.concurrent.atomic.AtomicInteger deleted=new java.util.concurrent.atomic.AtomicInteger(),rejected=new java.util.concurrent.atomic.AtomicInteger();List<Thread> threads=new ArrayList<>();
  for(int slot=0;slot<2;slot++){final int id=slot;Thread thread=new Thread(()->{await(go);try{race.beginDelete(id);deleted.incrementAndGet();}catch(java.io.IOException expected){rejected.incrementAndGet();}},"delete-slot-"+slot);threads.add(thread);thread.start();}go.countDown();for(Thread thread:threads)thread.join(5000);
  int survivors=(race.item(0).optBoolean("created")?1:0)+(race.item(1).optBoolean("created")?1:0);check("Concurrent deletions retain exactly one usable original environment",threads.stream().noneMatch(Thread::isAlive)&&deleted.get()==1&&rejected.get()==1&&survivors==1&&race.available(AppSettings.defaultSlot(race.root)));
 }
 static void routing()throws Exception{
  ProfileCatalog c=setup(3);BrandLaunchActivity brand=new BrandLaunchActivity();brand.route();check("Direct launch with no available environment routes to manager without indexing Profiles",brand.launched!=null&&brand.launched.target==WindowHomeActivity.class&&Profiles.lastActivity==-1&&brand.finished);
  c=setup(2,1,2);EnvironmentSpec.Identity identity=c.identity(2);brand=new BrandLaunchActivity();brand.route();check("Valid default launch keeps exact selected environment identity",Profiles.lastActivity==2&&brand.launched!=null&&Boolean.TRUE.equals(brand.launched.extras.get("forceWebMode"))&&c.identity(2).equals(identity));
  overview("Default launcher retains the selected one-shot identity",brand.launched,identity);
  check("Default startup lands on the environment dashboard without forcing a browser URL",!brand.launched.extras.containsKey("openBrowserDirect")&&!brand.launched.extras.containsKey("url"));
  BrandLaunchActivity listStart=new BrandLaunchActivity();AppSettings.put(listStart,"startupDirect","false");listStart.route();
  check("The saved environment-list startup still opens the manager",listStart.launched!=null&&listStart.launched.target==WindowHomeActivity.class&&listStart.finished);
  // Tab indices are the public four-action layout: environment, network, downloads, reading.
  for(int target:new int[]{0,1,3}){
   c=setup(7);Activity downloads=new DownloadCenterActivity();WorkspaceNavigation.select(downloads,2,target);
   check("Tab "+target+" with no environment returns to manager without indexing Profiles",downloads.launched!=null&&downloads.launched.target==WindowHomeActivity.class&&Profiles.lastActivity==-1&&downloads.finished);
  }
  for(int target:new int[]{1,3}){
   c=setup(7);WindowHomeActivity home=new WindowHomeActivity();WorkspaceNavigation.select(home,0,target);
   check("Manager offers creation for tab "+target+" when no environment is available",home.launched==null&&!home.finished&&!home.problem.isEmpty()&&Profiles.lastActivity==-1);
  }
  c=setup(2,1,2);Activity workspace=new DownloadCenterActivity();WorkspaceNavigation.select(workspace,2,0);
  check("Environment tab opens manager rather than an arbitrary profile",workspace.launched!=null&&workspace.launched.target==WindowHomeActivity.class&&Profiles.lastActivity==-1&&workspace.finished);
  WindowHomeActivity home=new WindowHomeActivity();WorkspaceNavigation.select(home,0,2);
  check("Downloads tab opens downloads while retaining environment manager",home.launched!=null&&home.launched.target==DownloadCenterActivity.class&&!home.finished&&Profiles.lastActivity==-1);
  workspace=new AppSettingsActivity();WorkspaceNavigation.select(workspace,-1,2);
  check("Settings has no selected tab and can open downloads",workspace.launched!=null&&workspace.launched.target==DownloadCenterActivity.class&&workspace.finished);
  c=setup(2,1,2);identity=c.identity(2);workspace=new DownloadCenterActivity();WorkspaceNavigation.select(workspace,2,3);
  check("Reading uses the selected default when no recent environment exists",Profiles.lastActivity==2&&workspace.launched!=null&&"reading".equals(workspace.launched.extras.get("openWindowAction"))&&!workspace.launched.extras.containsKey("manualEnvironmentOverview")&&c.identity(2).equals(identity));
  c.db.rows.get(1).put("opened",999L);EnvironmentSpec.Identity recent=c.identity(1);
  for(int target:new int[]{1,3}){
   workspace=new DownloadCenterActivity();WorkspaceNavigation.select(workspace,2,target);
   check("Tab "+target+" keeps the latest valid environment and exact action",Profiles.lastActivity==1&&workspace.launched!=null&&(target==1?"network":"reading").equals(workspace.launched.extras.get("openWindowAction"))&&!workspace.launched.extras.containsKey("manualEnvironmentOverview")&&c.identity(1).equals(recent));
  }
  c.db.rows.get(1).put("resetting",1);workspace=new DownloadCenterActivity();WorkspaceNavigation.select(workspace,2,3);
  check("Reading excludes a more recent unavailable environment",Profiles.lastActivity==2&&workspace.launched!=null&&"reading".equals(workspace.launched.extras.get("openWindowAction")));
  c=setup(2,1,2);home=new WindowHomeActivity();home.openWindow(2,"chat");overview("The standalone browser tab keeps the one-shot opening identity",home.launched,c.identity(2));
  check("The standalone browser tab goes directly to the browser without supplying a replacement URL",Boolean.TRUE.equals(home.launched.extras.get("openBrowserDirect"))&&!home.launched.extras.containsKey("url"));
  home=new WindowHomeActivity();WorkspaceNavigation.select(home,0,3);
  check("Reading from manager opens the recent environment with the reading action",Profiles.lastActivity==2&&home.launched!=null&&"reading".equals(home.launched.extras.get("openWindowAction"))&&!home.launched.extras.containsKey("manualEnvironmentOverview")&&!home.finished);
  workspace=new DownloadCenterActivity();WorkspaceNavigation.select(workspace,2,2);
  check("Reselecting downloads remains a no-op",workspace.launched==null&&!workspace.finished);
  home=new WindowHomeActivity();WorkspaceNavigation.select(home,0,0);
  check("Reselecting environment manager remains a no-op",home.launched==null&&!home.finished);
  for(int target:new int[]{-1,4}){workspace=new AppSettingsActivity();WorkspaceNavigation.select(workspace,-1,target);check("Invalid removed tab "+target+" does not navigate",workspace.launched==null&&!workspace.finished);}
 }
 static void workspaceRouting()throws Exception{
  ProfileCatalog c=setup(2,1,2);EnvironmentSpec.Identity kept=c.identity(2);
  Activity downloads=new DownloadCenterActivity();WorkspaceNavigation.selectPage(downloads,AppHub.DOWNLOADS,AppHub.ENVIRONMENTS);
  check("Five-item environment page opens the manager, not the legacy downloads index",downloads.launched!=null&&downloads.launched.target==WindowHomeActivity.class&&downloads.finished&&Profiles.lastActivity==-1);
  Activity settings=new AppSettingsActivity();WorkspaceNavigation.selectPage(settings,AppHub.SETTINGS,AppHub.DOWNLOADS);
  check("Five-item downloads page opens native downloads, not the legacy network index",settings.launched!=null&&settings.launched.target==DownloadCenterActivity.class&&settings.finished&&Profiles.lastActivity==-1);
  downloads=new DownloadCenterActivity();WorkspaceNavigation.selectPage(downloads,AppHub.DOWNLOADS,AppHub.SETTINGS);
  check("Five-item settings page stays native, not the legacy reading action",downloads.launched!=null&&downloads.launched.target==AppSettingsActivity.class&&downloads.finished&&Profiles.lastActivity==-1);
  WindowHomeActivity home=new WindowHomeActivity();WorkspaceNavigation.selectPage(home,AppHub.ENVIRONMENTS,AppHub.SETTINGS);
  check("Opening settings retains the environment manager",home.launched!=null&&home.launched.target==AppSettingsActivity.class&&!home.finished&&Profiles.lastActivity==-1);
  home=new WindowHomeActivity();WorkspaceNavigation.selectPage(home,AppHub.ENVIRONMENTS,AppHub.DOWNLOADS);
  check("Opening native downloads retains the environment manager",home.launched!=null&&home.launched.target==DownloadCenterActivity.class&&!home.finished&&Profiles.lastActivity==-1);
  for(int target:new int[]{AppHub.CHAT,AppHub.NETWORK}){
   downloads=new DownloadCenterActivity();WorkspaceNavigation.selectPage(downloads,AppHub.DOWNLOADS,target);
   check("Five-item page "+target+" uses the valid default when no recent environment exists",Profiles.lastActivity==2&&downloads.launched!=null&&(target==AppHub.CHAT?"chat":"network").equals(downloads.launched.extras.get("openWindowAction"))&&downloads.finished&&c.identity(2).equals(kept));
   if(target==AppHub.CHAT)overview("Standalone chat default carries the exact one-shot dashboard identity",downloads.launched,kept);
   else check("Standalone network default does not request a chat dashboard",!downloads.launched.extras.containsKey("manualEnvironmentOverview"));
  }
  c.db.rows.get(1).put("opened",999L);EnvironmentSpec.Identity recent=c.identity(1);
  for(int target:new int[]{AppHub.CHAT,AppHub.NETWORK}){
   downloads=new DownloadCenterActivity();WorkspaceNavigation.selectPage(downloads,AppHub.DOWNLOADS,target);
   check("Five-item page "+target+" preserves the most recent available environment identity",Profiles.lastActivity==1&&downloads.launched!=null&&(target==AppHub.CHAT?"chat":"network").equals(downloads.launched.extras.get("openWindowAction"))&&c.identity(1).equals(recent));
   if(target==AppHub.CHAT)overview("Standalone chat recent route carries profile 1 dashboard identity",downloads.launched,recent);
   else check("Standalone network recent route does not request a chat dashboard",!downloads.launched.extras.containsKey("manualEnvironmentOverview"));
  }
  settings=new AppSettingsActivity();WorkspaceNavigation.selectPage(settings,AppHub.SETTINGS,AppHub.CHAT);
  overview("Settings chat opens the actual recently selected profile 1 dashboard",settings.launched,recent);
  check("Settings browser tab resumes the recent browser without a forced homepage",Boolean.TRUE.equals(settings.launched.extras.get("openBrowserDirect"))&&!settings.launched.extras.containsKey("url"));
  check("Settings chat launches profile 1 once and finishes only its standalone screen",Profiles.lastActivity==1&&settings.finished&&c.identity(1).equals(recent));
  Activity extensions=new ExtensionsActivity();
  WorkspaceNavigation.selectPage(extensions,AppHub.EXTENSIONS,AppHub.CHAT);
  overview("Extensions resumes the recent browser with the current identity",extensions.launched,recent);
  check("Extensions finishes without forcing a homepage",extensions.finished&&Boolean.TRUE.equals(extensions.launched.extras.get("openBrowserDirect"))&&!extensions.launched.extras.containsKey("url"));
  extensions=new ExtensionsActivity();WorkspaceNavigation.selectPage(extensions,AppHub.EXTENSIONS,AppHub.EXTENSIONS);
  check("Extensions reselect stays in place",!extensions.finished&&extensions.launched==null);
  for(Activity source:new Activity[]{new AppSettingsActivity(),new DownloadCenterActivity(),new WindowHomeActivity()}){
   int page=source instanceof AppSettingsActivity?AppHub.SETTINGS:source instanceof DownloadCenterActivity?AppHub.DOWNLOADS:AppHub.ENVIRONMENTS;
   WorkspaceNavigation.selectPage(source,page,AppHub.EXTENSIONS);
   check("Extensions from page "+page+" retains only the manager",source.launched!=null&&source.launched.target==ExtensionsActivity.class
       &&(source.launched.flags&Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)!=0&&source.finished==(page!=AppHub.ENVIRONMENTS));
  }
  Object firstNonce=settings.launched.extras.get("manualEnvironmentOverview");
  settings=new AppSettingsActivity();WorkspaceNavigation.selectPage(settings,AppHub.SETTINGS,AppHub.CHAT);
  overview("A later settings chat opening carries a fresh current dashboard identity",settings.launched,recent);
  check("Separate explicit chat openings never replay the same dashboard nonce",firstNonce!=null&&!firstNonce.equals(settings.launched.extras.get("manualEnvironmentOverview")));
  home=new WindowHomeActivity();WorkspaceNavigation.selectPage(home,AppHub.ENVIRONMENTS,AppHub.CHAT);
  overview("Five-item chat entry preserves the environment manager's one-shot opening contract",home.launched,recent);
  check("Five-item chat entry retains the environment manager",!home.finished);
  c.db.rows.get(1).put("resetting",1);
  downloads=new DownloadCenterActivity();WorkspaceNavigation.selectPage(downloads,AppHub.DOWNLOADS,AppHub.NETWORK);
  check("Five-item network excludes an unavailable recent environment",Profiles.lastActivity==2&&"network".equals(downloads.launched.extras.get("openWindowAction")));
  settings=new AppSettingsActivity();WorkspaceNavigation.selectPage(settings,AppHub.SETTINGS,AppHub.CHAT);
  overview("Settings chat excludes a resetting recent profile and marks the actual fallback",settings.launched,kept);
  check("Unavailable profile 1 cannot receive a dashboard nonce for profile 2",Profiles.lastActivity==2&&Integer.valueOf(2).equals(settings.launched.extras.get("overviewSlot")));
  for(int target:new int[]{AppHub.CHAT,AppHub.NETWORK}){
   c=setup(7);downloads=new DownloadCenterActivity();WorkspaceNavigation.selectPage(downloads,AppHub.DOWNLOADS,target);
   check("Five-item page "+target+" without an environment returns to the manager",downloads.launched!=null&&downloads.launched.target==WindowHomeActivity.class&&Profiles.lastActivity==-1&&downloads.finished);
   home=new WindowHomeActivity();WorkspaceNavigation.selectPage(home,AppHub.ENVIRONMENTS,target);
   check("Manager stays available to create an environment for page "+target,home.launched==null&&!home.finished&&!home.problem.isEmpty()&&Profiles.lastActivity==-1);
  }
  for(int target:new int[]{AppHub.CHAT,AppHub.ENVIRONMENTS,AppHub.DOWNLOADS,AppHub.NETWORK,AppHub.SETTINGS,AppHub.EXTENSIONS}){
   MainActivity main=new MainActivity();WorkspaceNavigation.selectPage(main,-1,target);
   check("Owned MainActivity forwards page identity "+target+" to its hub",main.hub.selected==target&&main.hub.calls==1&&main.launched==null&&!main.finished);
  }
  settings=new AppSettingsActivity();WorkspaceNavigation.selectPage(settings,AppHub.SETTINGS,AppHub.SETTINGS);
  downloads=new DownloadCenterActivity();WorkspaceNavigation.selectPage(downloads,AppHub.DOWNLOADS,AppHub.DOWNLOADS);
  home=new WindowHomeActivity();WorkspaceNavigation.selectPage(home,AppHub.ENVIRONMENTS,AppHub.ENVIRONMENTS);
  check("Reselecting each standalone native destination is a no-op",settings.launched==null&&downloads.launched==null&&home.launched==null&&!settings.finished&&!downloads.finished&&!home.finished);
  for(int target:new int[]{-1,6,99}){
   settings=new AppSettingsActivity();WorkspaceNavigation.selectPage(settings,AppHub.SETTINGS,target);
   MainActivity main=new MainActivity();WorkspaceNavigation.selectPage(main,AppHub.NETWORK,target);
   check("Invalid workspace page "+target+" cannot launch or reach the hub",settings.launched==null&&!settings.finished&&main.hub.calls==0&&main.launched==null&&!main.finished);
  }
 }
 static void overview(String label,Intent intent,EnvironmentSpec.Identity identity){
  check(label,intent!=null&&"chat".equals(intent.extras.get("openWindowAction"))&&"environment-list-chat".equals(intent.extras.get("overviewSource"))&&identity.environmentId.equals(intent.extras.get("overviewEnvironmentId"))&&Integer.valueOf(identity.slot).equals(intent.extras.get("overviewSlot"))&&Integer.valueOf(identity.generation).equals(intent.extras.get("overviewGeneration"))&&Long.valueOf(123456L).equals(intent.extras.get("overviewRequestedAt"))&&String.valueOf(intent.extras.get("manualEnvironmentOverview")).matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"));
 }
 static void directBrowserRouting()throws Exception{
  ProfileCatalog c=setup(2,1,2);WindowHomeActivity home=new WindowHomeActivity();
  Intent details=EnvironmentOverviewUi.detailsOpening(home,2);
  check("Explicit environment details retain current identity without a direct-browser request","overview".equals(details.extras.get("openWindowAction"))&&!details.extras.containsKey("openBrowserDirect")&&c.identity(2).environmentId.equals(details.extras.get("overviewEnvironmentId"))&&Integer.valueOf(c.identity(2).generation).equals(details.extras.get("overviewGeneration")));
 }
 static void current()throws Exception{
  for(int selected=0;selected<8;selected++){int other=(selected+1)%8;ProfileCatalog c=setup(selected,selected,other);EnvironmentSpec.Identity keep=c.identity(other),gone=c.identity(selected);c.beginDelete(selected);check("Default deletion chooses actual remaining environment "+selected,AppSettings.defaultSlot(c.root)==other&&String.valueOf(other).equals(c.db.settings.get("defaultSlot")));check("Only deleted generation advances; remaining UUID and generation stay exact "+selected,c.identity(other).equals(keep)&&c.item(selected).optInt("generation")==gone.generation+1&&c.item(selected).optString("environmentId").equals(gone.environmentId)&&!c.item(selected).optBoolean("created")&&c.item(selected).optBoolean("deleting"));int generation=c.item(selected).optInt("generation");c.beginDelete(selected);check("Repeated deletion does not reassign or advance generation "+selected,c.item(selected).optInt("generation")==generation&&AppSettings.defaultSlot(c.root)==other);boolean last=false;try{c.beginDelete(other);}catch(java.io.IOException expected){last=true;}check("Every slot retains the existing last-environment guard "+other,last&&c.identity(other).equals(keep));}
  ProfileCatalog c=setup(2,0,1,2);EnvironmentSpec.Identity kept=c.identity(2);c.beginDelete(1);check("Deleting nondefault preserves actual selected identity",AppSettings.defaultSlot(c.root)==2&&c.identity(2).equals(kept));
  c=setup(2,1,2,3);c.db.rows.get(1).put("resetting",1);c.beginDelete(2);check("Fallback excludes reset-in-progress environment",AppSettings.defaultSlot(c.root)==3);
  c=setup(2,1,2);c.db.rows.get(1).put("resetting",1);c.beginDelete(2);check("Existing created-count guard permits deletion but no unavailable default is invented",AppSettings.defaultSlot(c.root)==-1&&"-1".equals(c.db.settings.get("defaultSlot"))&&c.item(1).optBoolean("created"));c.db.rows.get(1).put("resetting",0);check("A completed reset becomes an actual available fallback",AppSettings.defaultSlot(c.root)==1);
  c=setup(0,0,1);c.db.rows.get(0).put("resetting",1);check("Temporary reset fallback does not replace the saved logical default",AppSettings.defaultSlot(c.root)==1&&"0".equals(c.db.settings.get("defaultSlot")));c.beginDelete(1);check("Deleting a temporary fallback preserves the resetting default identity",AppSettings.defaultSlot(c.root)==-1&&"0".equals(c.db.settings.get("defaultSlot"))&&c.item(0).optBoolean("created"));c.db.rows.get(0).put("resetting",0);check("Completing reset returns to the same saved default",AppSettings.defaultSlot(c.root)==0);
  c=setup(6,1,2);check("Legacy deleted default is repaired durably",AppSettings.defaultSlot(c.root)==1&&"1".equals(c.db.settings.get("defaultSlot")));c.db.rows.get(6).put("created",1);c.db.rows.get(6).put("environment_id",UUID.randomUUID().toString());check("Reused old slot cannot inherit a repaired default",AppSettings.defaultSlot(c.root)==1);
  for(String invalid:new String[]{"not-a-slot","-1","99"}){c=setup(0,3);c.db.settings.put("defaultSlot",invalid);check("Malformed or missing default selects current available row "+invalid,AppSettings.defaultSlot(c.root)==3&&"3".equals(c.db.settings.get("defaultSlot")));}
  c=setup(3,3);c.db.rows.get(3).put("deleting",1);check("No available row is explicit absence",AppSettings.defaultSlot(c.root)==-1&&AppSettings.recentSlot(c.root)==-1);
  c=setup(0,0,1);c.db.rows.get(1).put("resetting",1);check("Setter rejects resetting default without changing selection",!AppSettings.defaultSlot(c.root,1)&&AppSettings.defaultSlot(c.root)==0);c.db.rows.get(1).put("resetting",0);c.db.rows.get(1).put("deleting",1);check("Setter rejects deleting default",!AppSettings.defaultSlot(c.root,1));check("Setter rejects absent slot",!AppSettings.defaultSlot(c.root,6));
  c=setup(0,0,1);android.os.Build.VERSION.SDK_INT=27;check("Legacy Android only selects supported slot zero",!AppSettings.defaultSlot(c.root,1)&&AppSettings.defaultSlot(c.root)==0);c.db.rows.get(0).put("created",0);check("Legacy Android does not route an unsupported fallback",AppSettings.defaultSlot(c.root)==-1);android.os.Build.VERSION.SDK_INT=35;
  c=setup(2,1,2);String before=c.db.rows.toString();c.db.failDefaultWrite=true;boolean failed=false;try{c.beginDelete(2);}catch(java.io.IOException expected){failed=true;}check("Default write failure rolls back deletion and generation",failed&&before.equals(c.db.rows.toString())&&"2".equals(c.db.settings.get("defaultSlot"))&&c.db.begins==c.db.ends);
  c=setup(2,1,2);c.db.rows.get(2).put("generation",Integer.MAX_VALUE);failed=false;try{c.beginDelete(2);}catch(java.io.IOException expected){failed=true;}check("Deletion cannot wrap stable identity generation",failed&&c.item(2).optBoolean("created")&&c.item(2).optInt("generation")==Integer.MAX_VALUE);
  c=setup(99,0,1);before=c.db.rows.toString();c.db.failDefaultWrite=true;failed=false;try{c.beginDelete(1);}catch(java.io.IOException expected){failed=true;}check("Failed stale-default repair aborts deletion without a false success",failed&&before.equals(c.db.rows.toString())&&"99".equals(c.db.settings.get("defaultSlot")));
  c=setup(0,0,1);c.db.rows.get(1).put("opened",999L);c.db.rows.get(1).put("resetting",1);check("Recent navigation excludes unavailable row",AppSettings.recentSlot(c.root)==0);
 }
 static void startupTransaction()throws Exception{
  ProfileCatalog profile=setup(0,0,1);
  profile.db.settings.put("startupDirect","true");
  EnvironmentSpec.Identity shown=profile.identity(1);
  String original=profile.db.settings.toString();
  profile.db.rows.get(1).put("environment_id",UUID.randomUUID().toString());
  check("An old picker cannot select a replacement in the same slot",
      !AppSettings.saveStartup(profile.root,shown.slot,shown.generation,shown.environmentId,false)
      &&original.equals(profile.db.settings.toString()));
  EnvironmentSpec.Identity replacement=profile.identity(1);
  profile.db.rows.get(1).put("generation",replacement.generation+1);
  check("Advancing the selected generation expires the old picker",
      !AppSettings.saveStartup(profile.root,replacement.slot,replacement.generation,replacement.environmentId,false)
      &&original.equals(profile.db.settings.toString()));
  EnvironmentSpec.Identity current=profile.identity(1);
  profile.db.failDefaultWrite=true;
  check("Failing default write leaves the direct-start option unchanged",
      !AppSettings.saveStartup(profile.root,current.slot,current.generation,current.environmentId,false)
      &&original.equals(profile.db.settings.toString()));
  profile.db.failDefaultWrite=false;
  profile.db.failStartupDirectWrite=true;
  check("Failing the second startup write rolls back the already-written default",
      !AppSettings.saveStartup(profile.root,current.slot,current.generation,current.environmentId,false)
      &&original.equals(profile.db.settings.toString())&&profile.db.begins==profile.db.ends);
  profile.db.failStartupDirectWrite=false;
  check("Retry commits both startup choices for the exact available identity",
      AppSettings.saveStartup(profile.root,current.slot,current.generation,current.environmentId,false)
      &&"1".equals(profile.db.settings.get("defaultSlot"))&&"false".equals(profile.db.settings.get("startupDirect"))
      &&profile.identity(1).equals(current));
 }
 public static void main(String[]args)throws Exception{if(Boolean.getBoolean("before"))baseline();else {current();concurrency();routing();workspaceRouting();directBrowserRouting();startupTransaction();}int passed=0;for(int i=0;i<checks.length();i++)if(checks.optJSONObject(i).optBoolean("pass"))passed++;System.out.println(J.obj("status",passed==checks.length()?"passed":"failed","passed",passed,"total",checks.length(),"checks",checks));if(passed!=checks.length())System.exit(1);}
}
class ProfileCatalog{static ProfileCatalog instance;final Context root=new Context();final SQLiteDatabase db=new SQLiteDatabase();static ProfileCatalog get(Context c){return instance;}SQLiteDatabase getReadableDatabase(){return db;}SQLiteDatabase getWritableDatabase(){return db;}/* CATALOG */}
class EnvironmentSpec{static JSONObject object(Object...x){return J.obj(x);}/* IDENTITY */}
class Profiles{static final int MAX=8;static int lastActivity=-1;static Class<?> activity(int slot){if(slot<0||slot>=MAX)throw new AssertionError("Invalid profile index");lastActivity=slot;return MainActivity.class;}}class UiPerfStats{static void catalogRead(){}}class DesignUi{static class Stars{static void setting(boolean b){}}}class QuietNotifications{static void clearCompletions(Context c){}}
class J{static JSONObject obj(Object...x){JSONObject o=new JSONObject();try{for(int i=0;i<x.length;i+=2)o.put((String)x[i],x[i+1]);}catch(Exception e){throw new RuntimeException(e);}return o;}}

/** Navigation dispatch boundary only; the real AppHub/View behavior is captured on Android. */
class AppHub{static final int CHAT=0,DOWNLOADS=1,ENVIRONMENTS=2,SETTINGS=3,NETWORK=4,EXTENSIONS=5;int selected=-1,calls;void select(int page){selected=page;calls++;}}
class MainActivity extends Activity{AppHub hub=new AppHub();}class DownloadCenterActivity extends Activity{}class AppSettingsActivity extends Activity{}class ExtensionsActivity extends Activity{}class AppUpdates{static void schedule(android.content.Context c){}}
class BrandLaunchActivity extends Activity{/* BRAND */}
class WindowHomeActivity extends Activity{String problem="";int lastWindow(){return AppSettings.recentSlot(this);}void showProblem(String message){problem=message;}/* OPEN_WINDOW */}

/** New 46 dependencies are boundary adapters only. The original catalogue/default
 * cases do not exercise global reply-policy methods, metadata I/O, or UI rendering.
 * A reply-policy snapshot being constructed/read here is an explicit scope failure;
 * the full actual policy is exercised by background-reply-policy/runtime-host.
 */
class BackgroundReplyPolicy {
  static final class Snapshot {
    final boolean known,enabled;final long revision;final int legacyPendingMask;
    Snapshot(boolean known,boolean enabled,long revision,int legacyPendingMask){
      throw new AssertionError("Global background policy is outside the default/catalogue host");
    }
    static Snapshot unknown(){throw new AssertionError("Global background policy is outside the default/catalogue host");}
  }
}
/** Production calls this as an invalidation signal; no metadata/database work is
 * performed synchronously here. Actual download invalidation is covered elsewhere. */
class DownloadLibrary {
  static final java.util.concurrent.atomic.AtomicInteger notifications=new java.util.concurrent.atomic.AtomicInteger();
  static void changed(Context context){if(context==null)throw new AssertionError("Missing catalogue notification context");notifications.incrementAndGet();}
}
/** Exact production opening/mark helpers; the monotonic clock is a declared adapter. */
class EnvironmentOverviewUi {
  /* OPENING_HELPERS */
}
class SystemClock{static long elapsedRealtime(){return 123456L;}}
class ReferenceUi{static void applyTabCrossfade(Activity activity){}}
