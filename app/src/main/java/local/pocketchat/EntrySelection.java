package local.pocketchat;
import org.json.*;import java.util.*;import java.io.IOException;

/** Selection constraints around the existing route chooser, parser and fixed-exit chain. */
final class EntrySelection {
  /** A ranker can only reorder the already authorized pool. It cannot introduce a node. */
  static List<String> ranked(List<String> fallback, JSONArray result) {
    if (result == null || result.length() != fallback.size()) return fallback;
    boolean[] seen = new boolean[fallback.size()];
    List<String> order = new ArrayList<>(fallback.size());
    for (int i = 0; i < result.length(); i++) {
      JSONObject item = result.optJSONObject(i);
      int index = item == null ? -1 : item.optInt("index", -1);
      if (index < 0 || index >= fallback.size() || seen[index]
          || !Integer.toString(index).equals(item.optString("id"))) return fallback;
      seen[index] = true;
      order.add(fallback.get(index));
    }
    return order;
  }

  static List<String> strings(JSONArray values){LinkedHashSet<String> out=new LinkedHashSet<>();if(values!=null)for(int i=0;i<values.length();i++){String name=values.optString(i);if(name.startsWith("Entry|"))out.add(name);}return new ArrayList<>(out);}
  static List<String> allowed(JSONObject config,List<String> nodes){
    String mode=config.optString("entryMode");if(mode.isEmpty())return new ArrayList<>(nodes);
    List<String> choices="manual".equals(mode)?Collections.singletonList(config.optString("entry")):strings(config.optJSONArray("entryPool"));
    Set<String> permitted=new HashSet<>(choices);List<String> out=new ArrayList<>();for(String node:nodes)if(permitted.contains(node))out.add(node);
    String chosen=config.optString("entry");if(out.remove(chosen))out.add(0,chosen);return out;
  }
  static void validate(JSONObject config,List<String> nodes)throws IOException{
    String mode=config.optString("entryMode");if(mode.isEmpty())return;
    if(!"manual".equals(mode)&&!NetworkOptimizationPolicy.pooled(mode))throw new IOException("请选择入口方式");
    Set<String> available=new HashSet<>(nodes);String chosen=config.optString("entry");if(!("latency".equals(mode)&&chosen.isEmpty())&&!available.contains(chosen))throw new IOException("当前入口不属于所选订阅，请重新选择");
    if(NetworkOptimizationPolicy.pooled(mode)){List<String> pool=strings(config.optJSONArray("entryPool"));if(pool.isEmpty())throw new IOException("请至少勾选一个入口");if(!available.containsAll(pool))throw new IOException("入口池包含其他订阅的入口，请重新选择");if(!chosen.isEmpty()&&!pool.contains(chosen))throw new IOException("当前入口不在勾选的入口池中");}
  }
  static String random(Collection<String> pool,Random random){if(pool.isEmpty())return "";return new ArrayList<>(pool).get(random.nextInt(pool.size()));}
  static String filter(List<String> names){StringBuilder value=new StringBuilder("^(?:");for(String name:names){if(value.length()>4)value.append('|');value.append(NativeNetwork.literalRegex(name));}return value.append(")$").toString();}
}
