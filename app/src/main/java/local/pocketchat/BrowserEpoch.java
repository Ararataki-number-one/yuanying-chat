package local.pocketchat;

import java.util.*;

final class BrowserEpoch {
  static boolean reusable(boolean handoff,boolean sameMode,long revision,long latest,
      String token,String authoritative,boolean sameRoute){
    return !handoff && sameMode && sameRoute && revision==latest && token.equals(authoritative);
  }
  static boolean needsPull(long committed,long remote,boolean present){
    return !present || committed<remote;
  }
  static final class Waiters {
    final List<Runnable> pending=new ArrayList<>();
    void cancel(){pending.clear();}
    List<Runnable> drain(Waiters owner){
      if(owner!=this)return List.of();
      List<Runnable> ready=new ArrayList<>(pending);
      cancel();
      return ready;
    }
  }
  static final class Download {
    private int id;
    private long generation;
    private boolean armed;
    void start(int id,long generation){this.id=id;this.generation=generation;armed=true;}
    void cancel(){armed=false;}
    boolean finish(int id,long generation){
      if(!armed||this.id!=id||this.generation!=generation)return false;
      armed=false;return true;
    }
  }
  static final class Once<T>{
    private String id;
    private int generation;
    private T value;
    void set(String id,int generation,T value){this.id=id;this.generation=generation;this.value=value;}
    T take(String id,int generation){
      T item=value; value=null;
      return Objects.equals(id,this.id)&&generation==this.generation?item:null;
    }
  }
  static final class Batch {
    final int total;
    int ok,rejected,errors,timedOut;
    private final BitSet done=new BitSet();
    private final Runnable complete;
    Batch(int total,Runnable complete){this.total=total;this.complete=complete;}
    synchronized void result(int index,Boolean accepted){
      if(done.get(index)||finished())return;
      done.set(index);
      if(accepted==null)errors++; else if(accepted)ok++;else rejected++;
      if(finished())complete.run();
    }
    synchronized void timeout(){
      if(finished())return;
      timedOut=total-done.cardinality();
      complete.run();
    }
    private boolean finished(){return timedOut>0 || done.cardinality()==total;}
    boolean success(){return ok==total;}
  }
}
