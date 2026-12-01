package local.pocketchat;

import java.util.*;

/** Pure-Java identity-bound saved-tabs filtering, capping, and restoration policy. */
final class SavedTabsCodec {
  static final class Result {
    final List<String> urls;
    final int selected;
    Result(List<String> urls,int selected){
      this.urls=Collections.unmodifiableList(new ArrayList<>(urls));
      this.selected=selected;
    }
  }

  private SavedTabsCodec() {}

  /** Filter to allowed public HTTP(S) URLs, cap at maxTabs, and clamp selected index. Returns null if empty. */
  static Result prepare(String environmentId,int generation,List<String> rawUrls,int selected,int maxTabs){
    if(environmentId==null||environmentId.isEmpty()||generation<0||rawUrls==null||maxTabs<=0)return null;
    List<String> clean=new ArrayList<>();
    for(String u:rawUrls){
      if(clean.size()>=maxTabs)break;
      if(u!=null&&BrowserAddressPolicy.allowed(u))clean.add(u);
    }
    if(clean.isEmpty())return null;
    int clamped=Math.max(0,Math.min(selected,clean.size()-1));
    return new Result(clean,clamped);
  }

  /** Validate persisted record strictly matches (environmentId, generation) before restoring any tab. */
  static Result restore(String expectedEnvId,int expectedGen,String storedEnvId,int storedGen,
      List<String> storedUrls,int storedSelected,int maxTabs){
    if(expectedEnvId==null||expectedEnvId.isEmpty()||expectedGen<0)return null;
    if(!expectedEnvId.equals(storedEnvId)||expectedGen!=storedGen)return null;
    return prepare(expectedEnvId,expectedGen,storedUrls,storedSelected,maxTabs);
  }
}
