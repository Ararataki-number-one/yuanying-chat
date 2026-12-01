package local.pocketchat;

import java.util.*;

/** Pure-Java entry latency scoping, badge grading, and deterministic latency sorting policy. */
final class EntryLatencyPolicy {
  static final int TONE_GREEN=1;
  static final int TONE_AMBER=0;
  static final int TONE_RED=-1;
  static final int TONE_MUTED=2;

  private EntryLatencyPolicy() {}

  static boolean scopeMatches(String scope,String subscriptionHash){
    if(subscriptionHash==null||subscriptionHash.isEmpty())return true;
    return scope!=null&&scope.endsWith(":"+subscriptionHash);
  }

  /** 0 = healthy measured, 1 = unmeasured, 2 = failed/timeout. */
  static int rank(int samples,int delay){
    if(samples<=0)return 1;
    return delay>0?0:2;
  }

  static String badgeText(int samples,int delay){
    if(delay>0)return delay+"ms";
    if(samples>0)return "超时";
    return "未测";
  }

  /** TONE_GREEN (<150ms), TONE_AMBER (150-400ms), TONE_RED (>400ms or timeout), TONE_MUTED (unmeasured). */
  static int badgeTone(int samples,int delay){
    if(delay>0){
      if(delay<150)return TONE_GREEN;
      if(delay<=400)return TONE_AMBER;
      return TONE_RED;
    }
    return samples>0?TONE_RED:TONE_MUTED;
  }

  /** Sort healthy low-latency entries first, then unmeasured in original order, then failed/timeout last. */
  static List<String> sortByLatency(List<String> entries,Map<String,int[]> samplesAndDelay){
    if(entries==null||entries.isEmpty())return new ArrayList<>();
    List<String> ordered=new ArrayList<>(entries);
    Map<String,Integer> index=new HashMap<>(entries.size()*2);
    for(int i=0;i<entries.size();i++)index.put(entries.get(i),i);
    ordered.sort((left,right)->{
      int[] sl=samplesAndDelay==null?null:samplesAndDelay.get(left);
      int[] sr=samplesAndDelay==null?null:samplesAndDelay.get(right);
      int ls=sl!=null&&sl.length>=2?sl[0]:0,ld=sl!=null&&sl.length>=2?sl[1]:-1;
      int rs=sr!=null&&sr.length>=2?sr[0]:0,rd=sr!=null&&sr.length>=2?sr[1]:-1;
      int rl=rank(ls,ld),rr=rank(rs,rd);
      if(rl!=rr)return Integer.compare(rl,rr);
      if(rl==0&&ld!=rd)return Integer.compare(ld,rd);
      return Integer.compare(index.getOrDefault(left,0),index.getOrDefault(right,0));
    });
    return ordered;
  }
}
