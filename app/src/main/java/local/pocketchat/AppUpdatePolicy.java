package local.pocketchat;

import java.io.*;
import java.net.URI;
import java.security.MessageDigest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The update channel accepts only the original production package and release assets. */
final class AppUpdatePolicy {
  static final String REPO="Ararataki-number-one/yuanying-chat";
  static final String FEED="https://raw.githubusercontent.com/"+REPO+"/app-updates/latest.json";
  static final String SIGNER="f0afa2ef2b9ac68020b374276318b12d2bb4de65d2a3b788194de551356b9434";
  static final String RELEASE_DOWNLOAD="https://github.com/"+REPO+"/releases/download/";
  static final Pattern RELEASE_TAG=Pattern.compile("v([0-9]+[.][0-9]+(?:[.][0-9]+)?)(?:-candidate([1-9][0-9]{0,2}))?-(gecko|chromium)");
  static final long MAX_APK=512L*1024*1024, DAY=24L*60*60*1000;
  static boolean channel(String value){return "stable".equals(value)||"beta".equals(value)||"candidate".equals(value);}
  static String versionChannel(String version){return version!=null&&version.matches("2[.]0[.][0-9]+")?"beta":"stable";}
  static String channelName(String channel){return "candidate".equals(channel)?"候选版":"beta".equals(channel)?"测试版":"正式版";}
  static boolean version(String version){return version!=null&&version.matches("(0|[1-9][0-9]{0,8})[.](0|[1-9][0-9]{0,8})([.](0|[1-9][0-9]{0,8}))?");}
  static String engineName(String value){
    if(!version(value))return "gecko";
    String[] parts=value.split("[.]");
    int major=Integer.parseInt(parts[0]),minor=Integer.parseInt(parts[1]),patch=parts.length==3?Integer.parseInt(parts[2]):0;
    return major>2||major==2&&(minor>1||minor==1&&patch>=21)?"chromium":"gecko";
  }
  static String tag(String version,String channel,int number){return "v"+version+("candidate".equals(channel)?"-candidate"+number:"")+"-"+engineName(version);}
  static String filename(String version){return "PocketChat-"+version+"-"+engineName(version)+"-arm64.apk";}
  static String asset(String version,String channel,int number){return RELEASE_DOWNLOAD+tag(version,channel,number)+"/"+filename(version);}
  static boolean validTag(Matcher match){return match.matches()&&version(match.group(1))&&engineName(match.group(1)).equals(match.group(3));}
  static String display(String version,String channel,int number){return version+("candidate".equals(channel)?" 候选"+number:"")+" · "+channelName(channel);}
  static boolean metadataOrigin(String url){
    if(url==null)return false;
    if(url.matches("https://api[.]github[.]com/"+"repos/"+REPO+"/releases[?]per_page=50&page=[1-4]"))return true;
    if(!url.startsWith(RELEASE_DOWNLOAD)||!url.endsWith("/release-manifest.json"))return false;
    String tag=url.substring(RELEASE_DOWNLOAD.length(),url.length()-"/release-manifest.json".length());
    return validTag(RELEASE_TAG.matcher(tag));
  }
  static boolean metadataTarget(String url,String origin){
    if(!metadataOrigin(origin))return false;if(origin.startsWith("https://api.github.com/"))return origin.equals(url);
    try{URI u=new URI(url);if(!"https".equals(u.getScheme())||u.getUserInfo()!=null||u.getFragment()!=null||u.getPort()!=-1&&u.getPort()!=443)return false;return url.equals(origin)||("release-assets.githubusercontent.com".equals(u.getHost())||"objects.githubusercontent.com".equals(u.getHost()))&&u.getRawPath()!=null&&u.getRawPath().startsWith("/github-production-release-asset");}catch(Exception invalid){return false;}
  }
  static boolean due(long now,long last,long interval){return last<=0||now<last||now-last>=interval;}
  static String asset(String version){return asset(version,versionChannel(version),0);}
  static void validate(String version,long code,long bytes,String sha,String signer,String url,String pkg,String abi,int minSdk)throws IOException {
    validate(version,code,bytes,sha,signer,url,pkg,abi,minSdk,versionChannel(version),0);
  }
  static void validate(String version,long code,long bytes,String sha,String signer,String url,String pkg,String abi,int minSdk,String channel,int number)throws IOException {
    boolean identity=version(version)&&channel(channel)&&("candidate".equals(channel)?number>=1&&number<=999:number==0&&versionChannel(version).equals(channel));
    if(!identity||code<=0||code>Integer.MAX_VALUE||bytes<=0||bytes>MAX_APK||sha==null||!sha.matches("[a-f0-9]{64}")||!SIGNER.equals(signer)||!asset(version,channel,number).equals(url)||!"local.pocketchat".equals(pkg)||!"arm64-v8a".equals(abi)||minSdk<26||minSdk>100)throw new IOException("更新信息不完整，请稍后重新检查");
  }
  static boolean feedRedirect(String url){try{URI u=new URI(url);return "https".equals(u.getScheme())&&u.getUserInfo()==null&&(u.getPort()==-1||u.getPort()==443)&&"raw.githubusercontent.com".equals(u.getHost())&&("/"+REPO+"/app-updates/latest.json").equals(u.getPath());}catch(Exception e){return false;}}
  static String hash(byte[] data){try{return Sha256.hash(data);}catch(Exception e){throw new IllegalStateException(e);}}
  static String hex(byte[] data){return Sha256.hex(data);}
  static void verifyExisting(File source,long bytes,String hash,java.util.function.BooleanSupplier cancelled)throws IOException {
    try(InputStream in=new FileInputStream(source)){verifyStream(in,null,bytes,hash,cancelled);}
  }

  static void copyVerified(InputStream in,File target,long bytes,String hash,java.util.function.BooleanSupplier cancelled)throws IOException {
    boolean verified=false;
    try {
      try(FileOutputStream out=new FileOutputStream(target)){verifyStream(in,out,bytes,hash,cancelled);}
      verified=true;
    } finally {if(!verified)target.delete();}
  }

  private static void verifyStream(InputStream in,FileOutputStream copy,long bytes,String hash,java.util.function.BooleanSupplier cancelled)throws IOException {
    try {
      MessageDigest digest=MessageDigest.getInstance("SHA-256");
      byte[] buffer=new byte[65536];
      long count=0;
      for(int read;(read=in.read(buffer))!=-1;){
        if(cancelled.getAsBoolean())throw new IOException("下载已取消");
        count+=read;
        if(count>bytes)throw new IOException("更新文件大小不符，请重新下载");
        if(copy!=null)copy.write(buffer,0,read);
        digest.update(buffer,0,read);
      }
      if(copy!=null)copy.getFD().sync();
      if(cancelled.getAsBoolean())throw new IOException("下载已取消");
      if(count!=bytes||!hex(digest.digest()).equals(hash))throw new IOException("更新文件不完整，请重新下载");
    } catch(java.security.NoSuchAlgorithmException impossible){throw new IOException(impossible);}
  }
}
