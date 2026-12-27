package local.pocketchat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** Only changed IDs are applied to the latest widget. An untouched row is never replaced. */
final class MemoOps {
  static String normalize(String raw) throws IOException {
    if(raw==null||raw.isEmpty())return raw;
    try {
      JSONObject root=new JSONObject(raw);
      if(migrate(root.optJSONArray("items")))return root.toString();
      return raw;
    }catch(JSONException bad){throw new IOException("待办格式无效",bad);}
  }
  static boolean migrate(JSONArray rows)throws JSONException{
    if(rows==null)return false;
    Set<String> seen=new HashSet<>();
    boolean changed=false;
    for(int i=0;i<rows.length();i++){
      JSONObject row=rows.getJSONObject(i);
      String id=row.optString("id","").trim();
      if(id.isEmpty()||!seen.add(id)){
        int attempt=0;
        do {
          id=UUID.nameUUIDFromBytes(("memo/"+i+"/"+row+"/"+attempt++).getBytes(StandardCharsets.UTF_8)).toString();
        }while(!seen.add(id));
        changed=true;
        row.put("id",id);
      }
    }
    return changed;
  }
  private static Map<String,JSONObject> rows(String raw)throws Exception{
    Map<String,JSONObject> result=new LinkedHashMap<>();
    if(raw==null||raw.isEmpty())return result;
    JSONArray items=new JSONObject(normalize(raw)).optJSONArray("items");
    for(int i=0;items!=null&&i<items.length();i++){
      JSONObject row=items.getJSONObject(i);
      result.put(row.getString("id"),row);
    }
    return result;
  }
  static String patch(String source,String edit,String current)throws IOException{
    try{
      var before=rows(source);
      var after=rows(edit);
      var latest=rows(current);
      JSONArray out=new JSONArray();
      for(String id:after.keySet()){
        if(!before.containsKey(id)&&!latest.containsKey(id))out.put(after.get(id));
      }
      for(var entry:latest.entrySet()){
        String id=entry.getKey();
        JSONObject row=entry.getValue();
        if(before.containsKey(id)){
          if(!after.containsKey(id))continue;
          if(before.get(id).optBoolean("done")!=after.get(id).optBoolean("done"))
            row.put("done",!row.optBoolean("done"));
        }
        out.put(row);
      }
      return J.obj("items",out).toString();
    }catch(Exception failure){throw new IOException("待办编辑冲突",failure);}
  }

  interface Save { void write(JSONObject value)throws Exception; }
  interface Apply { void write(String value)throws Exception; }
  static void prepare(JSONObject board,String target,Save save,Apply apply)throws Exception{
    board.put("projectionSha",Sha256.hash(target));
    board.put("projectionId",UUID.randomUUID().toString());
    board.put("pendingProjection",target);
    save.write(board);
    recover(board,save,apply);
  }
  static void recover(JSONObject board,Save save,Apply apply)throws Exception{
    if(!board.has("pendingProjection"))return;
    String target=board.getString("pendingProjection");
    if(!Sha256.hash(target).equals(board.getString("projectionSha")))throw new IOException("工作台投影校验失败");
    apply.write(target);
    board.remove("pendingProjection");
    save.write(board);
  }
}
