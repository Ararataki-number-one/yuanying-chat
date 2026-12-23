package local.pocketchat;

/** Contrast and reversible theme transitions, independent of Android rendering. */
public final class AppearancePaletteTest {
  static int checks;
  static void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
  static double linear(int channel){double v=channel/255.0;return v<=.04045?v/12.92:Math.pow((v+.055)/1.055,2.4);}
  static double luminance(int color){return .2126*linear(color>>16&255)+.7152*linear(color>>8&255)+.0722*linear(color&255);}
  static double contrast(int a,int b){double x=luminance(a),y=luminance(b);return (Math.max(x,y)+.05)/(Math.min(x,y)+.05);}
  public static void main(String[] args){
    check(AppearanceColors.mode("light").equals("default_light"),"Legacy light aliases Daylight");
    check(AppearanceColors.mode("dark").equals("obsidian_dark"),"Legacy dark aliases Obsidian");
    for(boolean systemDark:new boolean[]{false,true}){
      check(AppearanceColors.palette("system",systemDark)==(systemDark?2:1),"Follow the OS");
      check(AppearanceColors.palette("warm_studio",systemDark)==3,"Warm Studio stays warm");
      check(AppearanceColors.palette("default_light",systemDark)==1,"Daylight stays light");
      check(AppearanceColors.palette("obsidian_dark",systemDark)==2,"Obsidian stays dark");
    }
    int[] warmKeys={0xfff4f7fb,0xffffffff,0xfff8fafc,0xffe0e7f0,0xff172033,0xff64748b,0xff2468f2,0xffedf4ff,0xff16845b,0xffc93747};
    int[] expected={0xfff4efe6,0xfffbf8f2,0xffebe3d5,0xffddd3c2,0xff2b241d,0xff6e6255,0xffb96b2b,0xfff3e6d6,0xff2a7a56,0xffc44536};
    for(int i=0;i<expected.length;i++)check(AppearanceColors.color(warmKeys[i],3)==expected[i],"Warm token "+i);
    check(AppearanceColors.color(0xfff4f7fb,2)==0xff111216&&AppearanceColors.color(0xffffffff,2)==0xff1b1d23,"Charcoal surfaces");
    for(int[] role:AppearanceColors.PAIRS){
      for(int from=1;from<=3;from++)for(int to=1;to<=3;to++)
        check(AppearanceColors.color(role[from],to)==role[to],"Semantic role changes in place");
    }
    check(AppearanceColors.text(0x61172033,3)==0x612b241d,"Warm disabled text preserves alpha");
    check(AppearanceColors.color(0x182468f2,3)==0x18b96b2b,"Warm accent wash preserves alpha");
    check(contrast(0xffffffff,AppearanceColors.color(0xff1268ff,3))>=4.5,"Warm filled action label contrast");
    check(!BrowserOrientationPolicy.isTabletWide(599,920),"Landscape phone");
    check(!BrowserOrientationPolicy.isTabletWide(600,719),"Narrow tablet split screen");
    check(BrowserOrientationPolicy.isTabletWide(600,720),"Minimum wide tablet");
    class Workspace {}
    class SecondaryProfile extends Workspace {}
    class PortraitHelper {}
    check(BrowserOrientationPolicy.managementOrientation(599,Workspace.class,Workspace.class)==1,"Phone workspace locked portrait");
    check(BrowserOrientationPolicy.managementOrientation(600,Workspace.class,Workspace.class)==2,"Tablet workspace follows user");
    check(BrowserOrientationPolicy.managementOrientation(600,PortraitHelper.class,Workspace.class)==1,"Dedicated portrait helpers remain locked");
    check(BrowserOrientationPolicy.managementOrientation(599,SecondaryProfile.class,Workspace.class)==1,"Phone secondary profile remains portrait");
    check(BrowserOrientationPolicy.managementOrientation(600,SecondaryProfile.class,Workspace.class)==2,"Tablet secondary profile inherits workspace rotation");
    int[] semantic={0xfff4f7fb,0xffffffff,0xfff8fafc,0xffe0e7f0,0xff172033,0xff64748b,0xff2468f2,0xff16845b,0xffc93747,0xfff9fbfe,0xffedf4ff,0xfff0f2f6,0xfff0f5ff,0xffedf5ff,0xff1268ff};
    for(int key:semantic)for(boolean dark:new boolean[]{false,true}){
      int color=AppearanceColors.color(key,dark);
      check(AppearanceColors.color(color,dark)==color,"Repeated theme changes must not change a semantic role");
      check(AppearanceColors.color(AppearanceColors.color(color,!dark),dark)==color,"Theme transition must be reversible");
    }
    for(boolean dark:new boolean[]{false,true}){
      for(int paper:new int[]{0xffffffff,0xfff4f7fb,0xfff9fbfe,0xfff8fafc})for(int ink:new int[]{0xff172033,0xff64748b,0xff2468f2,0xff16845b,0xffc93747})
        check(contrast(AppearanceColors.color(ink,dark),AppearanceColors.color(paper,dark))>=4.5,"Native text needs AA contrast");
      check(contrast(0xffffffff,AppearanceColors.color(0xff1268ff,dark))>=4.5,"Filled actions need legible white text");
      check(AppearanceColors.text(0xffffffff,dark)==0xffffffff,"Filled-action labels retain white text");
    }
    System.out.println("{\"status\":\"passed\",\"checks\":"+checks+"}");
  }
}
