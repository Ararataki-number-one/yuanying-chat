package local.pocketchat;

import android.graphics.Matrix;
import android.graphics.Path;
import android.graphics.RectF;

/**
 * Cached 24-unit vector symbol library with optional duotone inner-tint silhouettes.
 * All paths are built once per icon instance (zero per-frame Path allocations).
 */
final class WorkspaceGlyphs {
  private WorkspaceGlyphs() {}

  /** Backward-compatible 3-arg overload. */
  static boolean build(String name,Path outline,Path ink) {
    return build(name,outline,ink,null);
  }

  /** Builds recognized symbols only; an unknown name leaves paths untouched. */
  static boolean build(String name,Path outline,Path ink,Path tint) {
    if(name==null)return false;
    switch(name){
      // --- Brand & Bespoke AI Homepage Presets ---
      case "brand":clear(outline,ink,tint);brand(outline,ink,tint);return true;
      case "ai-antigravity":clear(outline,ink,tint);aiAntigravity(outline,ink,tint);return true;
      case "ai-chatgpt":clear(outline,ink,tint);aiChatGpt(outline,tint);return true;
      case "ai-claude":clear(outline,ink,tint);aiClaude(outline,ink,tint);return true;
      case "ai-gemini":clear(outline,ink,tint);aiGemini(outline,ink,tint);return true;

      // --- 8 Per-Slot Environment Identity Emblems ---
      case "env-orbit":clear(outline,ink,tint);orbit(outline,ink,tint);return true;
      case "env-grid":clear(outline,ink,tint);envGrid(outline,tint);return true;
      case "env-layers":clear(outline,ink,tint);layers(outline,tint);return true;
      case "env-diamond":clear(outline,ink,tint);diamond(outline,ink,tint);return true;
      case "env-flower":clear(outline,ink,tint);flower(outline,ink,tint);return true;
      case "env-rings":clear(outline,ink,tint);rings(outline,tint);return true;
      case "env-hex":clear(outline,ink,tint);hex(outline,ink,tint);return true;
      case "env-arc":clear(outline,ink,tint);arch(outline,ink,tint);return true;

      // --- Specialized Browser & Network Feature Glyphs ---
      case "cookie":clear(outline,ink,tint);cookie(outline,ink,tint);return true;
      case "language":clear(outline,ink,tint);language(outline);return true;
      case "desktop":clear(outline,ink,tint);desktop(outline,tint);return true;
      case "phone":clear(outline,ink,tint);phone(outline,ink,tint);return true;
      case "network":clear(outline,ink,tint);network(outline,tint);return true;

      // --- Workspace & Document Symbols ---
      case "file-pdf":clear(outline,ink,tint);document(outline,tint);pdf(outline);return true;
      case "file-text":clear(outline,ink,tint);document(outline,tint);text(outline);return true;
      case "file-archive":clear(outline,ink,tint);document(outline,tint);archive(outline,ink);return true;
      case "node":clear(outline,ink,tint);node(outline,ink,tint);return true;
      case "source":clear(outline,ink,tint);source(outline,ink,tint);return true;
      case "browser":clear(outline,ink,tint);browser(outline,ink,tint);return true;
      case "appearance":clear(outline,ink,tint);appearance(outline,tint);return true;
      case "bell":clear(outline,ink,tint);bell(outline,ink,tint);return true;
      case "battery":clear(outline,ink,tint);battery(outline,ink,tint);return true;
      case "backup":clear(outline,ink,tint);backup(outline,ink,tint);return true;
      case "feedback":clear(outline,ink,tint);feedback(outline,tint);return true;
      case "folder":clear(outline,ink,tint);folder(outline,tint);return true;
      case "activity":clear(outline,ink,tint);activity(outline);return true;
      case "cpu":clear(outline,ink,tint);cpu(outline,tint);return true;

      // --- Sculpted Core UI & Browser Chrome Symbols ---
      case "home":clear(outline,ink,tint);home(outline,tint);return true;
      case "grid":clear(outline,ink,tint);grid(outline,tint);return true;
      case "more":clear(outline,ink,tint);more(ink);return true;
      case "shield":clear(outline,ink,tint);shield(outline,tint);return true;
      case "lock":clear(outline,ink,tint);lock(outline,ink,tint);return true;
      case "star":clear(outline,ink,tint);star(outline,tint);return true;
      case "refresh":clear(outline,ink,tint);refresh(outline);return true;
      case "share":clear(outline,ink,tint);share(outline);return true;
      case "trash":clear(outline,ink,tint);trash(outline,tint);return true;
      case "check":clear(outline,ink,tint);check(outline);return true;
      case "info":clear(outline,ink,tint);info(outline,ink,tint);return true;
      case "pause":clear(outline,ink,tint);pause(outline);return true;
      case "hamburger":clear(outline,ink,tint);hamburger(outline);return true;
      case "menu":clear(outline,ink,tint);menu(outline);return true;
      case "new":clear(outline,ink,tint);editNew(outline,tint);return true;
      case "plus":clear(outline,ink,tint);plus(outline);return true;
      case "arrow":clear(outline,ink,tint);arrow(outline);return true;
      case "back":clear(outline,ink,tint);back(outline);return true;
      case "chevron":clear(outline,ink,tint);chevron(outline);return true;
      case "chevron-right":clear(outline,ink,tint);chevronRight(outline);return true;
      case "close":clear(outline,ink,tint);close(outline);return true;
      case "file":clear(outline,ink,tint);document(outline,tint);fileLines(outline);return true;
      case "image":clear(outline,ink,tint);image(outline,ink,tint);return true;
      case "undo":clear(outline,ink,tint);undo(outline);return true;
      case "clipboard":clear(outline,ink,tint);clipboard(outline,tint);return true;
      case "search":clear(outline,ink,tint);search(outline,tint);return true;
      case "zoom":clear(outline,ink,tint);zoom(outline,tint);return true;
      case "rotate":clear(outline,ink,tint);rotate(outline,tint);return true;
      case "pin":clear(outline,ink,tint);pin(outline,tint);return true;
      case "tag":clear(outline,ink,tint);tag(outline,ink,tint);return true;
      case "audio":clear(outline,ink,tint);audio(outline);return true;
      case "shortcut":clear(outline,ink,tint);shortcut(outline,tint);return true;
      case "scan":clear(outline,ink,tint);scan(outline,tint);return true;
      case "torch":clear(outline,ink,tint);torch(outline,ink,tint);return true;
      default:return false;
    }
  }

  private static void clear(Path outline,Path ink,Path tint) {
    outline.rewind();ink.rewind();
    outline.setFillType(Path.FillType.WINDING);ink.setFillType(Path.FillType.WINDING);
    if(tint!=null){tint.rewind();tint.setFillType(Path.FillType.WINDING);}
  }

  static void roundedPolygon(Path path,float[] points) {
    int count=points.length/2;
    path.moveTo((points[0]+points[points.length-2])/2f,(points[1]+points[points.length-1])/2f);
    for(int i=0;i<count;i++){
      int next=(i+1)%count;
      path.quadTo(points[2*i],points[2*i+1],(points[2*i]+points[2*next])/2f,(points[2*i+1]+points[2*next+1])/2f);
    }
    path.close();
  }

  // ==================== Brand & Bespoke AI Homepage Presets ====================

  /** Sculpted levitation apex crest inside an architectural ring, harmonized with ic_brand.xml. */
  private static void brand(Path outline,Path ink,Path tint) {
    outline.addCircle(12f,12f,9.4f,Path.Direction.CW);
    Path apex=new Path();
    apex.moveTo(12f,5.6f);
    apex.lineTo(16.9f,14.8f);
    apex.quadTo(12f,12.9f,7.1f,14.8f);
    apex.close();
    outline.addPath(apex);
    if(tint!=null)tint.addPath(apex);
    ink.addCircle(12f,17.2f,1.45f,Path.Direction.CW);
  }

  /** Google Antigravity: sweeping upward levitation arch with floating core orb. */
  private static void aiAntigravity(Path outline,Path ink,Path tint) {
    Path arch=new Path();
    arch.moveTo(5.2f,18.4f);
    arch.cubicTo(8.1f,10.2f,9.9f,4.5f,12f,4.5f);
    arch.cubicTo(14.1f,4.5f,15.9f,10.2f,18.8f,18.4f);
    outline.addPath(arch);
    outline.moveTo(7.7f,14.2f);
    outline.quadTo(12f,11.6f,16.3f,14.2f);
    if(tint!=null){
      tint.moveTo(7.7f,14.2f);
      tint.cubicTo(9.4f,9.2f,10.6f,5.0f,12f,5.0f);
      tint.cubicTo(13.4f,5.0f,14.6f,9.2f,16.3f,14.2f);
      tint.quadTo(12f,11.8f,7.7f,14.2f);
      tint.close();
    }
    ink.addCircle(12f,17.9f,1.5f,Path.Direction.CW);
  }

  /** ChatGPT: crisp 6-blade interlaced hexagonal bloom around an open hexagonal core. */
  private static void aiChatGpt(Path outline,Path tint) {
    float cx=12f,cy=12f,rIn=3.1f,rMid=6.7f,rOut=8.7f;
    for(int k=0;k<6;k++){
      double a0=Math.toRadians(k*60-90);
      double a1=Math.toRadians(k*60-48);
      double a2=Math.toRadians(k*60+8);
      double a3=Math.toRadians((k+1)*60-90);
      float x0=cx+(float)Math.cos(a0)*rIn,y0=cy+(float)Math.sin(a0)*rIn;
      float x1=cx+(float)Math.cos(a1)*rOut,y1=cy+(float)Math.sin(a1)*rOut;
      float x2=cx+(float)Math.cos(a2)*rOut,y2=cy+(float)Math.sin(a2)*rOut;
      float x3=cx+(float)Math.cos(a3)*rMid,y3=cy+(float)Math.sin(a3)*rMid;
      outline.moveTo(x0,y0);
      outline.cubicTo(x1,y1,x2,y2,x3,y3);
    }
    if(tint!=null){
      for(int k=0;k<6;k++){
        double a=Math.toRadians(k*60-90);
        float x=cx+(float)Math.cos(a)*4.2f,y=cy+(float)Math.sin(a)*4.2f;
        if(k==0)tint.moveTo(x,y);else tint.lineTo(x,y);
      }
      tint.close();
    }
  }

  /** Claude: warm radial 10-ray starburst with organic alternating spoke rhythm. */
  private static void aiClaude(Path outline,Path ink,Path tint) {
    float cx=12f,cy=12f;
    for(int i=0;i<10;i++){
      double a=Math.toRadians(i*36-90);
      float rInner=2.8f;
      float rOuter=(i%2==0)?9.1f:7.2f;
      outline.moveTo(cx+(float)Math.cos(a)*rInner,cy+(float)Math.sin(a)*rInner);
      outline.lineTo(cx+(float)Math.cos(a)*rOuter,cy+(float)Math.sin(a)*rOuter);
    }
    ink.addCircle(cx,cy,1.65f,Path.Direction.CW);
    if(tint!=null)tint.addCircle(cx,cy,4.2f,Path.Direction.CW);
  }

  /** Gemini: concave 4-point celestial sparkle diamond + crisp companion micro-star. */
  private static void aiGemini(Path outline,Path ink,Path tint) {
    Path star=new Path();
    float cx=10.8f,cy=12.4f,r=8.2f,k=1.85f;
    star.moveTo(cx,cy-r);
    star.cubicTo(cx+k*0.4f,cy-k,cx+k,cy-k*0.4f,cx+r,cy);
    star.cubicTo(cx+k,cy+k*0.4f,cx+k*0.4f,cy+k,cx,cy+r);
    star.cubicTo(cx-k*0.4f,cy+k,cx-k,cy+k*0.4f,cx-r,cy);
    star.cubicTo(cx-k,cy-k*0.4f,cx-k*0.4f,cy-k,cx,cy-r);
    star.close();
    outline.addPath(star);
    if(tint!=null)tint.addPath(star);
    // Companion micro-sparkle at top-right
    float sx=18.7f,sy=5.6f,sr=2.5f,sk=0.55f;
    ink.moveTo(sx,sy-sr);
    ink.cubicTo(sx+sk*0.4f,sy-sk,sx+sk,sy-sk*0.4f,sx+sr,sy);
    ink.cubicTo(sx+sk,sy+sk*0.4f,sx+sk*0.4f,sy+sk,sx,sy+sr);
    ink.cubicTo(sx-sk*0.4f,sy+sk,sx-sk,sy+sk*0.4f,sx-sr,sy);
    ink.cubicTo(sx-sk,sy-sk*0.4f,sx-sk*0.4f,sy-sk,sx,sy-sr);
    ink.close();
  }

  // ==================== 8 Environment Emblems ====================

  /** Dual crossed orbital ellipses + central nucleus orb for slot 0 default environment. */
  private static void orbit(Path outline,Path ink,Path tint) {
    if(tint!=null)tint.addCircle(12f,12f,4.6f,Path.Direction.CW);
    Path ringA=new Path();
    ringA.addOval(new RectF(3.2f,7.8f,20.8f,16.2f),Path.Direction.CW);
    Matrix mA=new Matrix();mA.setRotate(-32f,12f,12f);ringA.transform(mA);
    Path ringB=new Path();
    ringB.addOval(new RectF(3.2f,7.8f,20.8f,16.2f),Path.Direction.CW);
    Matrix mB=new Matrix();mB.setRotate(32f,12f,12f);ringB.transform(mB);
    outline.addPath(ringA);
    outline.addPath(ringB);
    ink.addCircle(12f,12f,2.05f,Path.Direction.CW);
  }

  private static void envGrid(Path outline,Path tint) {
    RectF[] cells={
        new RectF(3.8f,3.8f,10.2f,10.2f),new RectF(13.8f,3.8f,20.2f,10.2f),
        new RectF(3.8f,13.8f,10.2f,20.2f),new RectF(13.8f,13.8f,20.2f,20.2f)
    };
    for(RectF r:cells){
      outline.addRoundRect(r,2.0f,2.0f,Path.Direction.CW);
      if(tint!=null)tint.addRoundRect(r,2.0f,2.0f,Path.Direction.CW);
    }
  }

  private static void layers(Path outline,Path tint) {
    Path top=new Path();
    top.moveTo(4.3f,7.2f);top.lineTo(11.2f,3.8f);
    top.quadTo(12f,3.4f,12.8f,3.8f);top.lineTo(19.7f,7.2f);
    top.quadTo(20.5f,7.8f,19.7f,8.4f);top.lineTo(12.8f,11.8f);
    top.quadTo(12f,12.2f,11.2f,11.8f);top.lineTo(4.3f,8.4f);
    top.quadTo(3.5f,7.8f,4.3f,7.2f);top.close();
    outline.addPath(top);
    if(tint!=null)tint.addPath(top);
    outline.moveTo(3.8f,12.1f);outline.lineTo(11.2f,15.8f);
    outline.quadTo(12f,16.2f,12.8f,15.8f);outline.lineTo(20.2f,12.1f);
    outline.moveTo(3.8f,16.4f);outline.lineTo(11.2f,20.1f);
    outline.quadTo(12f,20.5f,12.8f,20.1f);outline.lineTo(20.2f,16.4f);
  }

  private static void diamond(Path outline,Path ink,Path tint) {
    Path outer=new Path();
    outer.moveTo(11f,4.5f);outer.quadTo(12f,3.5f,13f,4.5f);
    outer.lineTo(19.5f,11f);outer.quadTo(20.5f,12f,19.5f,13f);
    outer.lineTo(13f,19.5f);outer.quadTo(12f,20.5f,11f,19.5f);
    outer.lineTo(4.5f,13f);outer.quadTo(3.5f,12f,4.5f,11f);outer.close();
    outline.addPath(outer);
    if(tint!=null)tint.addPath(outer);
    ink.moveTo(11.4f,9f);ink.quadTo(12f,8.4f,12.6f,9f);
    ink.lineTo(15f,11.4f);ink.quadTo(15.6f,12f,15f,12.6f);
    ink.lineTo(12.6f,15f);ink.quadTo(12f,15.6f,11.4f,15f);
    ink.lineTo(9f,12.6f);ink.quadTo(8.4f,12f,9f,11.4f);ink.close();
  }

  private static void flower(Path outline,Path ink,Path tint) {
    Path petals=new Path();
    petals.moveTo(12f,5.5f);
    petals.cubicTo(10.1f,2.8f,6.1f,2.8f,5.2f,5.2f);
    petals.cubicTo(2.8f,6.1f,2.8f,10.1f,5.5f,12f);
    petals.cubicTo(2.8f,13.9f,2.8f,17.9f,5.2f,18.8f);
    petals.cubicTo(6.1f,21.2f,10.1f,21.2f,12f,18.5f);
    petals.cubicTo(13.9f,21.2f,17.9f,21.2f,18.8f,18.8f);
    petals.cubicTo(21.2f,17.9f,21.2f,13.9f,18.5f,12f);
    petals.cubicTo(21.2f,10.1f,21.2f,6.1f,18.8f,5.2f);
    petals.cubicTo(17.9f,2.8f,13.9f,2.8f,12f,5.5f);petals.close();
    outline.addPath(petals);
    if(tint!=null)tint.addPath(petals);
    ink.addCircle(12f,12f,1.65f,Path.Direction.CW);
  }

  private static void rings(Path outline,Path tint) {
    outline.addCircle(8.6f,9.6f,5f,Path.Direction.CW);
    outline.addCircle(15.4f,14.4f,5f,Path.Direction.CW);
    if(tint!=null){
      tint.addCircle(8.6f,9.6f,5f,Path.Direction.CW);
      tint.addCircle(15.4f,14.4f,5f,Path.Direction.CW);
    }
  }

  private static void hex(Path outline,Path ink,Path tint) {
    Path h=new Path();
    h.moveTo(11.1f,3.9f);h.quadTo(12f,3.4f,12.9f,3.9f);
    h.lineTo(19.1f,7.5f);h.quadTo(20f,8f,20f,9f);
    h.lineTo(20f,15f);h.quadTo(20f,16f,19.1f,16.5f);
    h.lineTo(12.9f,20.1f);h.quadTo(12f,20.6f,11.1f,20.1f);
    h.lineTo(4.9f,16.5f);h.quadTo(4f,16f,4f,15f);
    h.lineTo(4f,9f);h.quadTo(4f,8f,4.9f,7.5f);h.close();
    outline.addPath(h);
    if(tint!=null)tint.addPath(h);
    ink.addCircle(12f,12f,2.05f,Path.Direction.CW);
  }

  private static void arch(Path outline,Path ink,Path tint) {
    Path outer=new Path();
    outer.moveTo(4f,19.8f);outer.lineTo(4f,11.5f);
    outer.cubicTo(4f,7.1f,7.6f,3.5f,12f,3.5f);
    outer.cubicTo(16.4f,3.5f,20f,7.1f,20f,11.5f);outer.lineTo(20f,19.8f);
    outline.addPath(outer);
    if(tint!=null){
      tint.addPath(outer);
      tint.close();
    }
    outline.moveTo(8f,19.8f);outline.lineTo(8f,11.5f);
    outline.cubicTo(8f,9.3f,9.8f,7.5f,12f,7.5f);
    outline.cubicTo(14.2f,7.5f,16f,9.3f,16f,11.5f);outline.lineTo(16f,19.8f);
    ink.addRoundRect(new RectF(10.9f,13f,13.1f,19.8f),1.1f,1.1f,Path.Direction.CW);
  }

  // ==================== Specialized Feature Glyphs ====================

  /** Sculpted bitten cookie with 3 balanced chocolate chips. */
  private static void cookie(Path outline,Path ink,Path tint) {
    Path body=new Path();
    RectF circle=new RectF(3.5f,3.5f,20.5f,20.5f);
    body.arcTo(circle,-8f,278f,true);
    body.cubicTo(12.2f,6.4f,14.2f,8.2f,16.2f,7.6f);
    body.cubicTo(16.0f,9.7f,17.9f,11.2f,20.4f,10.8f);
    body.close();
    outline.addPath(body);
    if(tint!=null)tint.addPath(body);
    ink.addCircle(8.6f,9.6f,1.15f,Path.Direction.CW);
    ink.addCircle(14.3f,14.8f,1.2f,Path.Direction.CW);
    ink.addCircle(8.9f,15.3f,1.05f,Path.Direction.CW);
  }

  /** Crisp international locale / translation mark (文 / A). */
  private static void language(Path outline) {
    // Stylized 文
    outline.moveTo(4.0f,6.7f);outline.lineTo(12.8f,6.7f);
    outline.moveTo(8.4f,4.1f);outline.lineTo(8.4f,6.7f);
    outline.moveTo(11.1f,6.7f);outline.cubicTo(10.3f,9.8f,7.8f,12.4f,4.8f,13.9f);
    outline.moveTo(6.4f,8.6f);outline.cubicTo(7.8f,10.6f,9.6f,12.2f,11.8f,13.4f);
    // Stylized A
    outline.moveTo(13.0f,19.6f);outline.lineTo(16.3f,11.0f);outline.lineTo(19.6f,19.6f);
    outline.moveTo(14.2f,16.8f);outline.lineTo(18.4f,16.8f);
  }

  /** Sleek wide-aspect desktop monitor. */
  private static void desktop(Path outline,Path tint) {
    RectF screen=new RectF(3.2f,4.4f,20.8f,15.6f);
    outline.addRoundRect(screen,2.3f,2.3f,Path.Direction.CW);
    if(tint!=null)tint.addRoundRect(screen,2.3f,2.3f,Path.Direction.CW);
    outline.moveTo(12f,15.6f);outline.lineTo(12f,19.4f);
    outline.moveTo(8.2f,19.4f);outline.lineTo(15.8f,19.4f);
  }

  /** Sleek rounded smartphone bezel with home bar. */
  private static void phone(Path outline,Path ink,Path tint) {
    RectF body=new RectF(6.5f,3.1f,17.5f,20.9f);
    outline.addRoundRect(body,2.6f,2.6f,Path.Direction.CW);
    if(tint!=null)tint.addRoundRect(body,2.6f,2.6f,Path.Direction.CW);
    outline.moveTo(10.2f,18.0f);outline.lineTo(13.8f,18.0f);
    ink.addCircle(12f,5.6f,0.75f,Path.Direction.CW);
  }

  /** High-speed route / latency bolt (also resolves NetworkWorkspaceUi "network" actions). */
  private static void network(Path outline,Path tint) {
    Path bolt=new Path();
    bolt.moveTo(13.2f,3.4f);
    bolt.lineTo(6.2f,12.8f);
    bolt.lineTo(11.6f,12.8f);
    bolt.lineTo(10.8f,20.6f);
    bolt.lineTo(17.8f,11.2f);
    bolt.lineTo(12.4f,11.2f);
    bolt.close();
    outline.addPath(bolt);
    if(tint!=null)tint.addPath(bolt);
  }

  // ==================== Workspace & Document Symbols ====================

  private static void document(Path outline,Path tint) {
    Path sheet=new Path();
    sheet.moveTo(6.4f,3.5f);sheet.lineTo(13.6f,3.5f);
    sheet.quadTo(14.15f,3.5f,14.55f,3.9f);sheet.lineTo(18.85f,8.2f);
    sheet.quadTo(19.25f,8.6f,19.25f,9.15f);sheet.lineTo(19.25f,18.85f);
    sheet.quadTo(19.25f,20.5f,17.6f,20.5f);sheet.lineTo(6.4f,20.5f);
    sheet.quadTo(4.75f,20.5f,4.75f,18.85f);sheet.lineTo(4.75f,5.15f);
    sheet.quadTo(4.75f,3.5f,6.4f,3.5f);sheet.close();
    outline.addPath(sheet);
    if(tint!=null)tint.addPath(sheet);
    outline.moveTo(13.5f,3.8f);outline.lineTo(13.5f,7.25f);
    outline.quadTo(13.5f,9f,15.25f,9f);outline.lineTo(18.9f,9f);
  }

  private static void pdf(Path outline) {
    outline.moveTo(7.7f,17.5f);
    outline.cubicTo(9.3f,16.5f,10.6f,14f,11.1f,11.4f);
    outline.cubicTo(11.5f,14.4f,12.8f,16.8f,15.7f,17.5f);
    outline.moveTo(8.3f,16.1f);outline.cubicTo(10.6f,15.2f,13.3f,15.1f,16.1f,15.7f);
  }

  private static void text(Path outline) {
    outline.moveTo(8f,12f);outline.lineTo(16f,12f);
    outline.moveTo(8f,15f);outline.lineTo(16f,15f);
    outline.moveTo(8f,18f);outline.lineTo(12.8f,18f);
  }

  private static void fileLines(Path outline) {
    outline.moveTo(8.2f,13.0f);outline.lineTo(15.8f,13.0f);
    outline.moveTo(8.2f,16.4f);outline.lineTo(13.4f,16.4f);
  }

  private static void archive(Path outline,Path ink) {
    ink.addRoundRect(new RectF(10.35f,10.5f,12.15f,11.9f),.3f,.3f,Path.Direction.CW);
    ink.addRoundRect(new RectF(11.85f,12.1f,13.65f,13.5f),.3f,.3f,Path.Direction.CW);
    ink.addRoundRect(new RectF(10.35f,13.7f,12.15f,15.1f),.3f,.3f,Path.Direction.CW);
    outline.addRoundRect(new RectF(10.2f,15.7f,13.8f,18.4f),.7f,.7f,Path.Direction.CW);
  }

  private static void node(Path outline,Path ink,Path tint) {
    outline.moveTo(9.6f,9.4f);outline.lineTo(5f,5.5f);
    outline.moveTo(14.4f,9.4f);outline.lineTo(19f,5.5f);
    outline.moveTo(12f,15.1f);outline.lineTo(12f,19.5f);
    outline.addCircle(12f,11.8f,3.3f,Path.Direction.CW);
    if(tint!=null)tint.addCircle(12f,11.8f,3.3f,Path.Direction.CW);
    ink.addCircle(5f,5.5f,1.95f,Path.Direction.CW);
    ink.addCircle(19f,5.5f,1.95f,Path.Direction.CW);
    ink.addCircle(12f,19.5f,1.95f,Path.Direction.CW);
  }

  private static void source(Path outline,Path ink,Path tint) {
    outline.moveTo(7f,3.5f);outline.lineTo(18.5f,3.5f);
    outline.quadTo(20.5f,3.5f,20.5f,5.5f);outline.lineTo(20.5f,17f);
    RectF front=new RectF(3.5f,6.5f,17.5f,20.5f);
    outline.addRoundRect(front,2.3f,2.3f,Path.Direction.CW);
    if(tint!=null)tint.addRoundRect(front,2.3f,2.3f,Path.Direction.CW);
    ink.addCircle(6.8f,10.9f,.9f,Path.Direction.CW);
    ink.addCircle(6.8f,15.8f,.9f,Path.Direction.CW);
    outline.moveTo(9.6f,10.9f);outline.lineTo(14.2f,10.9f);
    outline.moveTo(9.6f,15.8f);outline.lineTo(14.2f,15.8f);
  }

  private static void browser(Path outline,Path ink,Path tint) {
    RectF frame=new RectF(3.5f,4f,20.5f,20.5f);
    outline.addRoundRect(frame,2.6f,2.6f,Path.Direction.CW);
    if(tint!=null)tint.addRoundRect(new RectF(3.5f,4f,20.5f,8.2f),2.6f,2.6f,Path.Direction.CW);
    outline.moveTo(3.7f,8.2f);outline.lineTo(20.3f,8.2f);
    ink.addCircle(6.2f,6.1f,.65f,Path.Direction.CW);
    outline.addCircle(12f,14.2f,3.7f,Path.Direction.CW);
    ink.moveTo(13.8f,12.4f);ink.lineTo(12.65f,14.85f);
    ink.lineTo(10.2f,16f);ink.lineTo(11.35f,13.55f);ink.close();
  }

  private static void appearance(Path outline,Path tint) {
    Path moon=new Path();
    moon.moveTo(12.1f,3.5f);
    moon.cubicTo(7.35f,3.45f,3.5f,7.25f,3.5f,12f);
    moon.cubicTo(3.5f,16.7f,7.3f,20.5f,12f,20.5f);
    moon.cubicTo(15.9f,20.5f,19.2f,17.85f,20.2f,14.3f);
    moon.cubicTo(17.65f,15.6f,14.5f,15.05f,12.5f,13.05f);
    moon.cubicTo(9.95f,10.5f,9.8f,6.35f,12.1f,3.5f);moon.close();
    outline.addPath(moon);
    if(tint!=null)tint.addPath(moon);
  }

  private static void bell(Path outline,Path ink,Path tint) {
    Path body=new Path();
    body.moveTo(12f,4.5f);
    body.cubicTo(8.7f,4.5f,6.4f,7.05f,6.4f,10.5f);
    body.lineTo(6.4f,12.4f);body.quadTo(6.4f,15.1f,4.8f,17f);
    body.quadTo(4.25f,17.8f,5.3f,17.8f);body.lineTo(18.7f,17.8f);
    body.quadTo(19.75f,17.8f,19.2f,17f);body.quadTo(17.6f,15.1f,17.6f,12.4f);
    body.lineTo(17.6f,10.5f);body.cubicTo(17.6f,7.05f,15.3f,4.5f,12f,4.5f);body.close();
    outline.addPath(body);
    if(tint!=null)tint.addPath(body);
    ink.addRoundRect(new RectF(10.95f,2.5f,13.05f,5.1f),1.05f,1.05f,Path.Direction.CW);
    outline.moveTo(10.2f,20.1f);outline.quadTo(12f,21.8f,13.8f,20.1f);
  }

  private static void battery(Path outline,Path ink,Path tint) {
    RectF body=new RectF(3.25f,6.5f,18.9f,17.5f);
    outline.addRoundRect(body,2.2f,2.2f,Path.Direction.CW);
    if(tint!=null)tint.addRoundRect(body,2.2f,2.2f,Path.Direction.CW);
    outline.moveTo(21.2f,10f);outline.lineTo(21.2f,14f);
    ink.moveTo(11.4f,8.7f);ink.lineTo(7.8f,12.65f);ink.lineTo(10.7f,12.65f);
    ink.lineTo(9.8f,15.3f);ink.lineTo(14.1f,11.2f);ink.lineTo(11.2f,11.2f);ink.close();
  }

  private static void backup(Path outline,Path ink,Path tint) {
    if(tint!=null)tint.addRoundRect(new RectF(3.5f,12.4f,20.5f,20.5f),2.1f,2.1f,Path.Direction.CW);
    outline.moveTo(7.3f,9.6f);outline.lineTo(5.4f,9.6f);outline.lineTo(3.5f,12.4f);
    outline.lineTo(3.5f,18.4f);outline.quadTo(3.5f,20.5f,5.6f,20.5f);
    outline.lineTo(18.4f,20.5f);outline.quadTo(20.5f,20.5f,20.5f,18.4f);
    outline.lineTo(20.5f,12.4f);outline.lineTo(18.6f,9.6f);outline.lineTo(16.7f,9.6f);
    outline.moveTo(3.8f,12.4f);outline.lineTo(7.6f,12.4f);
    outline.moveTo(16.4f,12.4f);outline.lineTo(20.2f,12.4f);
    outline.moveTo(12f,14f);outline.lineTo(12f,3.5f);
    outline.moveTo(8.7f,6.8f);outline.lineTo(12f,3.5f);outline.lineTo(15.3f,6.8f);
    ink.addRoundRect(new RectF(9.5f,16.7f,14.5f,18.1f),.7f,.7f,Path.Direction.CW);
  }

  private static void feedback(Path outline,Path tint) {
    Path bubble=new Path();
    bubble.moveTo(6.1f,3.5f);bubble.lineTo(17.9f,3.5f);
    bubble.quadTo(20.5f,3.5f,20.5f,6.1f);bubble.lineTo(20.5f,14.8f);
    bubble.quadTo(20.5f,17.4f,17.9f,17.4f);bubble.lineTo(9f,17.4f);
    bubble.lineTo(4.8f,20.5f);bubble.lineTo(5.35f,17.3f);
    bubble.quadTo(3.5f,16.85f,3.5f,14.8f);bubble.lineTo(3.5f,6.1f);
    bubble.quadTo(3.5f,3.5f,6.1f,3.5f);bubble.close();
    outline.addPath(bubble);
    if(tint!=null)tint.addPath(bubble);
    outline.moveTo(8.3f,13.5f);outline.lineTo(9f,10.8f);outline.lineTo(13.7f,6.1f);
    outline.lineTo(16f,8.4f);outline.lineTo(11.3f,13.1f);outline.close();
    outline.moveTo(12.45f,7.35f);outline.lineTo(14.75f,9.65f);
  }

  private static void folder(Path outline,Path tint) {
    Path f=new Path();
    f.moveTo(5.6f,5f);f.lineTo(9.4f,5f);
    f.quadTo(10.3f,5f,10.9f,5.75f);f.lineTo(12.2f,7.5f);
    f.lineTo(18.4f,7.5f);f.quadTo(20.5f,7.5f,20.5f,9.6f);
    f.lineTo(20.5f,17.4f);f.quadTo(20.5f,19.5f,18.4f,19.5f);
    f.lineTo(5.6f,19.5f);f.quadTo(3.5f,19.5f,3.5f,17.4f);
    f.lineTo(3.5f,7.1f);f.quadTo(3.5f,5f,5.6f,5f);f.close();
    outline.addPath(f);
    if(tint!=null)tint.addPath(f);
  }

  private static void activity(Path outline) {
    outline.moveTo(3.2f,12.2f);outline.lineTo(6.8f,12.2f);
    outline.lineTo(9.4f,5.6f);outline.lineTo(14.3f,18.4f);
    outline.lineTo(17.1f,12.2f);outline.lineTo(20.8f,12.2f);
  }

  private static void cpu(Path outline,Path tint) {
    RectF body=new RectF(6.5f,6.5f,17.5f,17.5f);
    outline.addRoundRect(body,2.2f,2.2f,Path.Direction.CW);
    if(tint!=null)tint.addRoundRect(body,2.2f,2.2f,Path.Direction.CW);
    outline.addRoundRect(new RectF(10.1f,10.1f,13.9f,13.9f),.8f,.8f,Path.Direction.CW);
    outline.moveTo(9.8f,3.6f);outline.lineTo(9.8f,6.5f);
    outline.moveTo(14.2f,3.6f);outline.lineTo(14.2f,6.5f);
    outline.moveTo(9.8f,17.5f);outline.lineTo(9.8f,20.4f);
    outline.moveTo(14.2f,17.5f);outline.lineTo(14.2f,20.4f);
    outline.moveTo(3.6f,9.8f);outline.lineTo(6.5f,9.8f);
    outline.moveTo(3.6f,14.2f);outline.lineTo(6.5f,14.2f);
    outline.moveTo(17.5f,9.8f);outline.lineTo(20.4f,9.8f);
    outline.moveTo(17.5f,14.2f);outline.lineTo(20.4f,14.2f);
  }

  // ==================== Sculpted Core UI & Browser Chrome Symbols ====================

  /** Sculpted rounded house with smooth curved roof peak and arched doorway. */
  private static void home(Path outline,Path tint) {
    outline.moveTo(3.6f,10.7f);
    outline.lineTo(10.8f,4.3f);
    outline.quadTo(12f,3.3f,13.2f,4.3f);
    outline.lineTo(20.4f,10.7f);
    Path house=new Path();
    house.moveTo(5.6f,9.4f);
    house.lineTo(5.6f,18.2f);
    house.quadTo(5.6f,20.2f,7.6f,20.2f);
    house.lineTo(16.4f,20.2f);
    house.quadTo(18.4f,20.2f,18.4f,18.2f);
    house.lineTo(18.4f,9.4f);
    outline.addPath(house);
    if(tint!=null){
      tint.moveTo(12f,4.1f);tint.lineTo(18.4f,9.8f);tint.lineTo(18.4f,18.2f);
      tint.quadTo(18.4f,20.2f,16.4f,20.2f);tint.lineTo(7.6f,20.2f);
      tint.quadTo(5.6f,20.2f,5.6f,18.2f);tint.lineTo(5.6f,9.8f);tint.close();
    }
    outline.moveTo(9.7f,20.2f);
    outline.lineTo(9.7f,14.9f);
    outline.quadTo(9.7f,13.2f,11.4f,13.2f);
    outline.lineTo(12.6f,13.2f);
    outline.quadTo(14.3f,13.2f,14.3f,14.9f);
    outline.lineTo(14.3f,20.2f);
  }

  /** Four optically balanced squircle tiles for browser tools. */
  private static void grid(Path outline,Path tint) {
    RectF[] tiles={
        new RectF(4.0f,4.0f,10.3f,10.3f),new RectF(13.7f,4.0f,20.0f,10.3f),
        new RectF(4.0f,13.7f,10.3f,20.0f),new RectF(13.7f,13.7f,20.0f,20.0f)
    };
    for(RectF r:tiles){
      outline.addRoundRect(r,2.2f,2.2f,Path.Direction.CW);
      if(tint!=null)tint.addRoundRect(r,2.2f,2.2f,Path.Direction.CW);
    }
  }

  /** Optical iOS-spaced horizontal ellipsis for menu triggers. */
  private static void more(Path ink) {
    for(float x:new float[]{6.2f,12f,17.8f})ink.addCircle(x,12f,1.55f,Path.Direction.CW);
  }

  /** Smooth sculpted security shield with optically centered checkmark. */
  private static void shield(Path outline,Path tint) {
    Path body=new Path();
    body.moveTo(12f,2.9f);
    body.cubicTo(14.8f,4.6f,17.5f,5.4f,19.7f,5.8f);
    body.lineTo(19.7f,11.6f);
    body.cubicTo(19.7f,16.5f,16.2f,19.8f,12f,21.2f);
    body.cubicTo(7.8f,19.8f,4.3f,16.5f,4.3f,11.6f);
    body.lineTo(4.3f,5.8f);
    body.cubicTo(6.5f,5.4f,9.2f,4.6f,12f,2.9f);
    body.close();
    outline.addPath(body);
    if(tint!=null)tint.addPath(body);
    outline.moveTo(8.8f,12.1f);outline.lineTo(11.0f,14.4f);outline.lineTo(15.6f,9.6f);
  }

  /** Precision padlock with smooth shackle arch and solid keyhole. */
  private static void lock(Path outline,Path ink,Path tint) {
    RectF body=new RectF(5.2f,10.4f,18.8f,20.6f);
    outline.addRoundRect(body,3.0f,3.0f,Path.Direction.CW);
    if(tint!=null)tint.addRoundRect(body,3.0f,3.0f,Path.Direction.CW);
    outline.moveTo(8.2f,10.4f);outline.lineTo(8.2f,7.3f);
    outline.arcTo(new RectF(8.2f,3.5f,15.8f,11.1f),180f,180f,false);
    outline.lineTo(15.8f,10.4f);
    ink.addCircle(12f,14.7f,1.2f,Path.Direction.CW);
    outline.moveTo(12f,15.5f);outline.lineTo(12f,17.5f);
  }

  /** Soft-cornered rounded 5-point star. */
  private static void star(Path outline,Path tint) {
    float[] pts=new float[20];
    for(int i=0;i<10;i++){
      double angle=-Math.PI/2.0+i*Math.PI/5.0;
      float radius=(i%2==0)?9.4f:4.6f;
      pts[2*i]=12f+(float)Math.cos(angle)*radius;
      pts[2*i+1]=12.2f+(float)Math.sin(angle)*radius;
    }
    Path s=new Path();
    roundedPolygon(s,pts);
    outline.addPath(s);
    if(tint!=null)tint.addPath(s);
  }

  /** Precision circular reload sweep with clean tangential chevron. */
  private static void refresh(Path outline) {
    outline.arcTo(new RectF(4.4f,4.4f,19.6f,19.6f),35f,295f,true);
    outline.moveTo(15.3f,4.1f);outline.lineTo(19.1f,7.5f);outline.lineTo(14.6f,8.8f);
  }

  /** Sculpted rounded share tray + upward arrow. */
  private static void share(Path outline) {
    outline.moveTo(12f,14.6f);outline.lineTo(12f,3.8f);
    outline.moveTo(8.4f,7.4f);outline.lineTo(12f,3.8f);outline.lineTo(15.6f,7.4f);
    outline.moveTo(7.4f,10.2f);outline.lineTo(6.2f,10.2f);
    outline.quadTo(4.4f,10.2f,4.4f,12.0f);outline.lineTo(4.4f,18.4f);
    outline.quadTo(4.4f,20.2f,6.2f,20.2f);outline.lineTo(17.8f,20.2f);
    outline.quadTo(19.6f,20.2f,19.6f,18.4f);outline.lineTo(19.6f,12.0f);
    outline.quadTo(19.6f,10.2f,17.8f,10.2f);outline.lineTo(16.6f,10.2f);
  }

  /** Sculpted rounded waste bin with curved top handle and balanced ribs. */
  private static void trash(Path outline,Path tint) {
    outline.moveTo(4.4f,6.4f);outline.lineTo(19.6f,6.4f);
    outline.moveTo(9.0f,6.4f);outline.lineTo(9.0f,4.8f);
    outline.quadTo(9.0f,3.6f,10.2f,3.6f);outline.lineTo(13.8f,3.6f);
    outline.quadTo(15.0f,3.6f,15.0f,4.8f);outline.lineTo(15.0f,6.4f);
    Path bin=new Path();
    bin.moveTo(6.2f,6.4f);bin.lineTo(7.1f,18.5f);
    bin.quadTo(7.25f,20.4f,9.15f,20.4f);bin.lineTo(14.85f,20.4f);
    bin.quadTo(16.75f,20.4f,16.9f,18.5f);bin.lineTo(17.8f,6.4f);
    outline.addPath(bin);
    if(tint!=null){tint.addPath(bin);tint.close();}
    outline.moveTo(10.1f,10.4f);outline.lineTo(10.1f,16.4f);
    outline.moveTo(13.9f,10.4f);outline.lineTo(13.9f,16.4f);
  }

  private static void check(Path outline) {
    outline.moveTo(5.2f,12.3f);outline.lineTo(9.8f,16.9f);outline.lineTo(19.0f,7.2f);
  }

  private static void info(Path outline,Path ink,Path tint) {
    outline.addCircle(12f,12f,8.8f,Path.Direction.CW);
    if(tint!=null)tint.addCircle(12f,12f,8.8f,Path.Direction.CW);
    outline.moveTo(12f,11.2f);outline.lineTo(12f,16.4f);
    ink.addCircle(12f,7.9f,1.05f,Path.Direction.CW);
  }

  private static void pause(Path outline) {
    outline.moveTo(8.5f,5.4f);outline.lineTo(8.5f,18.6f);
    outline.moveTo(15.5f,5.4f);outline.lineTo(15.5f,18.6f);
  }

  private static void hamburger(Path outline) {
    outline.moveTo(4.0f,6.5f);outline.lineTo(20.0f,6.5f);
    outline.moveTo(4.0f,12.0f);outline.lineTo(20.0f,12.0f);
    outline.moveTo(4.0f,17.5f);outline.lineTo(20.0f,17.5f);
  }

  private static void menu(Path outline) {
    outline.moveTo(4.5f,8.5f);outline.lineTo(19.5f,8.5f);
    outline.moveTo(4.5f,15.5f);outline.lineTo(14.5f,15.5f);
  }

  /** Clean rounded compose square + diagonal precision stylus. */
  private static void editNew(Path outline,Path tint) {
    if(tint!=null)tint.addRoundRect(new RectF(4.2f,5.2f,18.8f,19.8f),2.6f,2.6f,Path.Direction.CW);
    outline.moveTo(12.8f,5.2f);outline.lineTo(6.8f,5.2f);
    outline.quadTo(4.2f,5.2f,4.2f,7.8f);outline.lineTo(4.2f,17.2f);
    outline.quadTo(4.2f,19.8f,6.8f,19.8f);outline.lineTo(16.2f,19.8f);
    outline.quadTo(18.8f,19.8f,18.8f,17.2f);outline.lineTo(18.8f,11.2f);
    outline.moveTo(10.0f,14.0f);outline.lineTo(10.8f,10.8f);outline.lineTo(17.8f,3.8f);
    outline.quadTo(18.6f,3.0f,19.4f,3.8f);outline.lineTo(20.2f,4.6f);
    outline.quadTo(21.0f,5.4f,20.2f,6.2f);outline.lineTo(13.2f,13.2f);outline.close();
  }

  private static void plus(Path outline) {
    outline.moveTo(5.5f,12f);outline.lineTo(18.5f,12f);
    outline.moveTo(12f,5.5f);outline.lineTo(12f,18.5f);
  }

  private static void arrow(Path outline) {
    outline.moveTo(12f,18.5f);outline.lineTo(12f,5.5f);
    outline.moveTo(6.5f,11.0f);outline.lineTo(12f,5.5f);outline.lineTo(17.5f,11.0f);
  }

  private static void back(Path outline) {
    outline.moveTo(14.5f,5.4f);outline.lineTo(7.9f,12f);outline.lineTo(14.5f,18.6f);
  }

  private static void chevron(Path outline) {
    outline.moveTo(6.8f,9.6f);outline.lineTo(12f,14.8f);outline.lineTo(17.2f,9.6f);
  }

  private static void chevronRight(Path outline) {
    outline.moveTo(9.5f,5.4f);outline.lineTo(16.1f,12f);outline.lineTo(9.5f,18.6f);
  }

  private static void close(Path outline) {
    outline.moveTo(6.4f,6.4f);outline.lineTo(17.6f,17.6f);
    outline.moveTo(17.6f,6.4f);outline.lineTo(6.4f,17.6f);
  }

  private static void image(Path outline,Path ink,Path tint) {
    RectF frame=new RectF(3.5f,3.5f,20.5f,20.5f);
    outline.addRoundRect(frame,3.2f,3.2f,Path.Direction.CW);
    if(tint!=null)tint.addRoundRect(frame,3.2f,3.2f,Path.Direction.CW);
    ink.addCircle(8.4f,8.5f,1.4f,Path.Direction.CW);
    outline.moveTo(4.4f,17.6f);outline.lineTo(9.8f,12.2f);
    outline.lineTo(13.5f,15.8f);outline.lineTo(16.4f,13.0f);outline.lineTo(20.0f,16.8f);
  }

  private static void undo(Path outline) {
    outline.moveTo(4.6f,9.2f);outline.lineTo(14.0f,9.2f);
    outline.cubicTo(21.4f,9.2f,21.4f,19.4f,14.0f,19.4f);outline.lineTo(8.5f,19.4f);
    outline.moveTo(8.4f,5.2f);outline.lineTo(4.2f,9.2f);outline.lineTo(8.4f,13.2f);
  }

  /** Clean open-top rounded clipboard with raised clasp pill (zero overlapping stroke lines). */
  private static void clipboard(Path outline,Path tint) {
    RectF clasp=new RectF(8.6f,3.1f,15.4f,6.7f);
    outline.addRoundRect(clasp,1.6f,1.6f,Path.Direction.CW);
    Path board=new Path();
    board.moveTo(8.6f,5.0f);board.lineTo(6.8f,5.0f);
    board.quadTo(5.0f,5.0f,5.0f,6.8f);board.lineTo(5.0f,18.8f);
    board.quadTo(5.0f,20.6f,6.8f,20.6f);board.lineTo(17.2f,20.6f);
    board.quadTo(19.0f,20.6f,19.0f,18.8f);board.lineTo(19.0f,6.8f);
    board.quadTo(19.0f,5.0f,17.2f,5.0f);board.lineTo(15.4f,5.0f);
    outline.addPath(board);
    if(tint!=null){tint.addPath(board);tint.close();}
    outline.moveTo(8.5f,11.6f);outline.lineTo(15.5f,11.6f);
    outline.moveTo(8.5f,15.4f);outline.lineTo(13.4f,15.4f);
  }

  private static void search(Path outline,Path tint) {
    outline.addCircle(10.7f,10.7f,6.3f,Path.Direction.CW);
    if(tint!=null)tint.addCircle(10.7f,10.7f,6.3f,Path.Direction.CW);
    outline.moveTo(15.3f,15.3f);outline.lineTo(19.9f,19.9f);
  }

  private static void zoom(Path outline,Path tint) {
    outline.addCircle(10.7f,10.7f,6.3f,Path.Direction.CW);
    if(tint!=null)tint.addCircle(10.7f,10.7f,6.3f,Path.Direction.CW);
    outline.moveTo(15.3f,15.3f);outline.lineTo(19.9f,19.9f);
    outline.moveTo(8.2f,10.7f);outline.lineTo(13.2f,10.7f);
    outline.moveTo(10.7f,8.2f);outline.lineTo(10.7f,13.2f);
  }

  /** Universal 45-degree tilted phone framed by symmetric curved rotation arrows. */
  private static void rotate(Path outline,Path tint) {
    Path phone=new Path();
    phone.addRoundRect(new RectF(8.3f,5.7f,15.7f,18.3f),1.9f,1.9f,Path.Direction.CW);
    Matrix tilt=new Matrix();tilt.setRotate(-45f,12f,12f);phone.transform(tilt);
    outline.addPath(phone);
    if(tint!=null)tint.addPath(phone);
    // Top-right clockwise arc + chevron
    RectF arcRect=new RectF(3.1f,3.1f,20.9f,20.9f);
    outline.arcTo(arcRect,-68f,46f,true);
    outline.moveTo(19.0f,6.4f);outline.lineTo(20.1f,9.4f);outline.lineTo(17.0f,9.1f);
    // Bottom-left clockwise arc + chevron
    outline.arcTo(arcRect,112f,46f,true);
    outline.moveTo(5.0f,17.6f);outline.lineTo(3.9f,14.6f);outline.lineTo(7.0f,14.9f);
  }

  private static void pin(Path outline,Path tint) {
    Path drop=new Path();
    drop.moveTo(12f,21.0f);
    drop.cubicTo(12f,21.0f,5.6f,14.6f,5.6f,9.9f);
    drop.arcTo(new RectF(5.6f,3.5f,18.4f,16.3f),180f,180f,false);
    drop.cubicTo(18.4f,14.6f,12f,21.0f,12f,21.0f);
    drop.close();
    outline.addPath(drop);
    if(tint!=null)tint.addPath(drop);
    outline.addCircle(12f,9.9f,2.3f,Path.Direction.CW);
  }

  private static void tag(Path outline,Path ink,Path tint) {
    Path body=new Path();
    body.moveTo(4.2f,11.1f);body.lineTo(4.2f,5.8f);
    body.quadTo(4.2f,4.2f,5.8f,4.2f);body.lineTo(11.1f,4.2f);
    body.lineTo(19.6f,12.7f);body.quadTo(20.6f,13.7f,19.6f,14.7f);
    body.lineTo(14.7f,19.6f);body.quadTo(13.7f,20.6f,12.7f,19.6f);body.close();
    outline.addPath(body);
    if(tint!=null)tint.addPath(body);
    ink.addCircle(8.4f,8.4f,1.25f,Path.Direction.CW);
  }

  private static void audio(Path outline) {
    outline.moveTo(4.6f,10.0f);outline.lineTo(4.6f,14.0f);
    outline.moveTo(8.3f,7.0f);outline.lineTo(8.3f,17.0f);
    outline.moveTo(12.0f,4.6f);outline.lineTo(12.0f,19.4f);
    outline.moveTo(15.7f,7.0f);outline.lineTo(15.7f,17.0f);
    outline.moveTo(19.4f,10.0f);outline.lineTo(19.4f,14.0f);
  }

  private static void shortcut(Path outline,Path tint) {
    if(tint!=null)tint.addRoundRect(new RectF(4.2f,5.6f,18.4f,19.8f),2.5f,2.5f,Path.Direction.CW);
    outline.moveTo(12.4f,5.6f);outline.lineTo(6.7f,5.6f);
    outline.quadTo(4.2f,5.6f,4.2f,8.1f);outline.lineTo(4.2f,17.3f);
    outline.quadTo(4.2f,19.8f,6.7f,19.8f);outline.lineTo(15.9f,19.8f);
    outline.quadTo(18.4f,19.8f,18.4f,17.3f);outline.lineTo(18.4f,11.6f);
    outline.moveTo(11.6f,12.4f);outline.lineTo(19.8f,4.2f);
    outline.moveTo(15.2f,4.2f);outline.lineTo(19.8f,4.2f);outline.lineTo(19.8f,8.8f);
  }

  /** Precision 4-corner QR viewfinder brackets with horizontal optical scan beam. */
  private static void scan(Path outline,Path tint) {
    if(tint!=null)tint.addRoundRect(new RectF(7.2f,7.2f,16.8f,16.8f),2.0f,2.0f,Path.Direction.CW);
    // Top-left corner
    outline.moveTo(4.2f,8.6f);outline.lineTo(4.2f,6.4f);outline.quadTo(4.2f,4.2f,6.4f,4.2f);outline.lineTo(8.6f,4.2f);
    // Top-right corner
    outline.moveTo(15.4f,4.2f);outline.lineTo(17.6f,4.2f);outline.quadTo(19.8f,4.2f,19.8f,6.4f);outline.lineTo(19.8f,8.6f);
    // Bottom-right corner
    outline.moveTo(19.8f,15.4f);outline.lineTo(19.8f,17.6f);outline.quadTo(19.8f,19.8f,17.6f,19.8f);outline.lineTo(15.4f,19.8f);
    // Bottom-left corner
    outline.moveTo(8.6f,19.8f);outline.lineTo(6.4f,19.8f);outline.quadTo(4.2f,19.8f,4.2f,17.6f);outline.lineTo(4.2f,15.4f);
    // Horizontal scan line
    outline.moveTo(5.6f,12.0f);outline.lineTo(18.4f,12.0f);
  }

  /** Clean vertical flashlight silhouette with twin top light beams. */
  private static void torch(Path outline,Path ink,Path tint) {
    Path body=new Path();
    body.moveTo(8.4f,7.2f);body.lineTo(15.6f,7.2f);
    body.lineTo(14.3f,10.8f);body.lineTo(14.3f,18.8f);
    body.quadTo(14.3f,20.2f,12.9f,20.2f);body.lineTo(11.1f,20.2f);
    body.quadTo(9.7f,20.2f,9.7f,18.8f);body.lineTo(9.7f,10.8f);
    body.close();
    outline.addPath(body);
    if(tint!=null)tint.addPath(body);
    outline.moveTo(12.0f,3.0f);outline.lineTo(12.0f,4.8f);
    outline.moveTo(7.4f,4.0f);outline.lineTo(8.6f,5.2f);
    outline.moveTo(16.6f,4.0f);outline.lineTo(15.4f,5.2f);
    ink.addCircle(12.0f,13.6f,1.1f,Path.Direction.CW);
  }
}
