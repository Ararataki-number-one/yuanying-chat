package local.pocketchat;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;
import org.json.JSONObject;

/** Native, read-only environment dashboard. Drawing and rendering never perform network I/O. */
@android.annotation.SuppressLint("ViewConstructor") // Built by EnvironmentOverviewUi with a validated slot and actions, never inflated.
final class EnvironmentOverviewDashboard extends LinearLayout {
  final MainActivity a;
  final int slot;
  final TextView clock,flag,connection,region,ip,source,homePage,notes,group,progress,browser,language,zone,agent;
  final ImageView statusDot;
  final LinearLayout statusPill,headerHost,body,footer;
  final Button check,query,audit,enterButton,copyIpBtn;
  final View notesDivider,notesRow,groupDivider,groupRow;
  final List<LinearLayout> cards=new ArrayList<>();
  String lastCopyableIp="";
  private final WorkbenchMetrics metrics;
  int paletteCanvas;
  boolean ipCopiedFeedback;
  int lastTone=-99;
  private final Runnable resetCopyIpIcon=new Runnable(){
    @Override public void run(){
      ipCopiedFeedback=false;
      updateCopyIpGlyph();
    }
  };
  EnvironmentOverviewDashboard(MainActivity a,int slot,Runnable inspect,Runnable queryIp,Runnable inspectIdentity,Runnable details,Runnable enter){
    this(a,slot,inspect,queryIp,inspectIdentity,details,enter,null);
  }
  EnvironmentOverviewDashboard(MainActivity a,int slot,Runnable inspect,Runnable queryIp,Runnable inspectIdentity,Runnable details,Runnable enter,Runnable back){
    super(a);this.a=a;this.slot=slot;setOrientation(VERTICAL);setBackgroundColor(ReferenceUi.canvasBg());setContentDescription("环境仪表盘");
    headerHost=new LinearLayout(a){@Override protected void onMeasure(int width,int height){super.onMeasure(MeasureSpec.makeMeasureSpec(Math.min(MeasureSpec.getSize(width),a.dp(1080)),MeasureSpec.EXACTLY),height);}};
    headerHost.setOrientation(VERTICAL);headerHost.setPadding(a.dp(18),a.dp(12),a.dp(18),a.dp(6));
    headerHost.setClipChildren(false);headerHost.setClipToPadding(false);
    FrameLayout headerCentered=new FrameLayout(a);
    headerCentered.setClipChildren(false);headerCentered.setClipToPadding(false);
    headerCentered.addView(headerHost,new FrameLayout.LayoutParams(-1,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL));
    addView(headerCentered,new LinearLayout.LayoutParams(-1,-2));

    body=new LinearLayout(a){@Override protected void onMeasure(int width,int height){super.onMeasure(MeasureSpec.makeMeasureSpec(Math.min(MeasureSpec.getSize(width),a.dp(1080)),MeasureSpec.EXACTLY),height);}};
    body.setOrientation(VERTICAL);body.setPadding(a.dp(18),a.dp(4),a.dp(18),a.dp(24));
    FrameLayout centered=new FrameLayout(a);centered.addView(body,new FrameLayout.LayoutParams(-1,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL));
    ScrollView scroll=new ScrollView(a);scroll.setFillViewport(true);scroll.setClipToPadding(false);NativeControls.prepare(scroll);scroll.addView(centered);
    FrameLayout viewport=new FrameLayout(a);
    viewport.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
    ReferenceUi.attachScrollTopEdge(viewport,scroll);
    View bottomFade=new View(a);bottomFade.setBackground(EnvironmentWorkspaceStyle.scrollEdge(a));
    bottomFade.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    viewport.addView(bottomFade,new FrameLayout.LayoutParams(-1,a.dp(22),Gravity.BOTTOM));
    addView(viewport,new LinearLayout.LayoutParams(-1,0,1));

    LinearLayout header=DesignUi.row(a);header.setGravity(Gravity.CENTER_VERTICAL);
    if(back!=null){
      Button backBtn=ReferenceUi.iconButton(a,"back","返回",()->{ReferenceUi.hapticClick(header);back.run();});
      backBtn.setPadding(0,0,0,0);backBtn.setElevation(0f);
      backBtn.setBackground(DesignUi.glass(a,21));
      GlassMotion.press(backBtn,true);
      ReferenceUi.attachPressScale(backBtn,0.90f);
      LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(a.dp(42),a.dp(42));bp.setMarginEnd(a.dp(10));
      header.addView(backBtn,bp);
    }
    EnvironmentWorkspaceStyle.Emblem emblem=new EnvironmentWorkspaceStyle.Emblem(a,false);
    emblem.bind(slot);
    LinearLayout.LayoutParams embLp=new LinearLayout.LayoutParams(a.dp(36),a.dp(36));embLp.setMarginEnd(a.dp(10));
    header.addView(emblem,embLp);
    TextView title=ReferenceUi.displayTitle(a,Profiles.display(a,slot),true);
    title.setPadding(0,0,a.dp(8),0);title.setMaxLines(2);
    header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
    TextView badge=ReferenceUi.mono(ReferenceUi.microTag(a,String.format(Locale.ROOT,"%02d",slot+1),0));
    header.addView(badge,new LinearLayout.LayoutParams(-2,-2));
    headerHost.addView(header);
    clock=ReferenceUi.tabular(ReferenceUi.workspaceText(a,"",12,ReferenceUi.secondaryInk(),false));
    clock.setPadding(a.dp(back!=null?52:2),a.dp(5),0,a.dp(2));headerHost.addView(clock);

    metrics=new WorkbenchMetrics(a,"当前环境","线路核验","指纹配置");
    body.addView(metrics,new LinearLayout.LayoutParams(-1,-2));
    WorkspaceGrid grid=new WorkspaceGrid(a,12,0);
    body.addView(grid,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout networkColumn=DesignUi.column(a);
    grid.addView(networkColumn,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout hero=card(networkColumn);
    FrameLayout heroHead=new FrameLayout(a);
    View globe=new View(a);globe.setBackground(new Globe());globe.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    heroHead.addView(globe,new FrameLayout.LayoutParams(a.dp(168),a.dp(124),Gravity.END|Gravity.CENTER_VERTICAL));
    LinearLayout heroCopy=DesignUi.column(a);
    LinearLayout statusRow=DesignUi.row(a);statusRow.setGravity(Gravity.CENTER_VERTICAL);
    flag=label("◎",26,ReferenceUi.brandBlue(),false);flag.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    statusRow.addView(flag,new LinearLayout.LayoutParams(0,-2,1));
    statusPill=DesignUi.row(a);statusPill.setGravity(Gravity.CENTER_VERTICAL);
    statusPill.setPadding(a.dp(9),a.dp(5),a.dp(10),a.dp(5));
    statusDot=new ImageView(a);statusDot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams dotLp=new LinearLayout.LayoutParams(a.dp(9),a.dp(9));dotLp.setMarginEnd(a.dp(6));
    statusPill.addView(statusDot,dotLp);
    connection=ReferenceUi.crisp(ReferenceUi.workspaceText(a,"正在准备",12,ReferenceUi.brandBlue(),true));
    connection.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,11.5f);connection.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    statusPill.addView(connection);
    statusRow.addView(statusPill);
    heroCopy.addView(statusRow);

    region=ReferenceUi.crisp(ReferenceUi.workspaceText(a,"地区未取得",15,ReferenceUi.inkPrimary(),true));
    region.setTypeface(ReferenceUi.TYPE_SEMIBOLD);region.setPadding(0,a.dp(18),0,a.dp(5));heroCopy.addView(region);
    LinearLayout ipRow=DesignUi.row(a);ipRow.setGravity(Gravity.CENTER_VERTICAL);
    ip=ReferenceUi.mono(ReferenceUi.crisp(ReferenceUi.workspaceText(a,"IP：查询中…",21,ReferenceUi.inkPrimary(),true)));
    ip.setTextDirection(View.TEXT_DIRECTION_LTR);ip.setTextIsSelectable(true);
    ipRow.addView(ip,new LinearLayout.LayoutParams(-2,-2));
    copyIpBtn=ReferenceUi.iconButton(a,"clipboard","复制出口 IP",this::copyExitIp);
    copyIpBtn.setMinimumWidth(0);copyIpBtn.setMinimumHeight(0);
    copyIpBtn.setBackground(new android.graphics.drawable.RippleDrawable(
        android.content.res.ColorStateList.valueOf(ReferenceUi.tone(0x160067d8,0x286da4ff)),
        new ReferenceSurfaces.AdaptiveSurface(a,10,0xfff2f4f8,0xff232732,0x16111827,0x22ffffff),
        new ReferenceSurfaces.AdaptiveSurface(a,10,Color.WHITE,Color.WHITE)));
    ReferenceUi.attachPressScale(copyIpBtn,0.90f);
    copyIpBtn.setVisibility(View.GONE);
    LinearLayout.LayoutParams cipLp=new LinearLayout.LayoutParams(a.dp(34),a.dp(34));
    cipLp.setMarginStart(a.dp(8));
    ipRow.addView(copyIpBtn,cipLp);
    heroCopy.addView(ipRow,new LinearLayout.LayoutParams(-1,-2));
    source=ReferenceUi.tabular(ReferenceUi.prose(ReferenceUi.workspaceText(a,"线路核验结果会在这里显示",12,ReferenceUi.secondaryInk(),false)));
    source.setPadding(0,a.dp(8),0,a.dp(16));heroCopy.addView(source);
    heroHead.addView(heroCopy,new FrameLayout.LayoutParams(-1,-2));hero.addView(heroHead);

    LinearLayout actions=DesignUi.row(a);
    check=DesignUi.button(a,"检测线路",false,()->{ReferenceUi.hapticClick(hero);inspect.run();});
    query=DesignUi.button(a,"代理 IP 查询 ↗",false,()->{ReferenceUi.hapticClick(hero);queryIp.run();});
    styleHeroActions();
    actions.addView(check,new LinearLayout.LayoutParams(0,-2,1));
    LinearLayout.LayoutParams qp=new LinearLayout.LayoutParams(0,-2,1.15f);qp.setMarginStart(a.dp(8));actions.addView(query,qp);
    hero.addView(actions);

    LinearLayout window=card(networkColumn);heading(window,"窗口信息",null);
    homePage=row(window,"默认主页",BrowserHomePresets.summary(BrowserPreferences.home(Profiles.context(a,slot)),BrowserPreferences.customHomeSites(a)),false,false);
    notesDivider=addSpecDivider(window);
    notes=row(window,"备注","",false,false);
    notesRow=window.getChildAt(window.getChildCount()-1);
    groupDivider=addSpecDivider(window);
    group=row(window,"分组","",false,false);
    groupRow=window.getChildAt(window.getChildCount()-1);
    progress=row(window,"网络状态","正在准备环境",true,false);

    LinearLayout identity=card(grid);
    audit=DesignUi.button(a,"指纹检测 ↗",false,()->{ReferenceUi.hapticClick(identity);inspectIdentity.run();});
    styleAuditPill();
    heading(identity,"指纹信息",audit);
    row(identity,"系统 / 内核","Android "+Build.VERSION.RELEASE+" / 独立 Chromium "+CefriumEngine.chromiumVersion(),false,false);
    browser=row(identity,"浏览器模板","浏览器未打开",true,false);
    language=row(identity,"请求语言","跟随独立 Chromium",true,false);
    zone=row(identity,"网页时区","尚未观测",true,false);
    agent=row(identity,"User Agent","尚未观测",true,true);agent.setMaxLines(3);agent.setEllipsize(TextUtils.TruncateAt.END);agent.setTextIsSelectable(true);
    View sep=ReferenceUi.modalDivider(a,0);
    LinearLayout.LayoutParams sepLp=(LinearLayout.LayoutParams)sep.getLayoutParams();
    sepLp.topMargin=a.dp(10);sepLp.setMarginStart(0);sepLp.setMarginEnd(0);
    identity.addView(sep,sepLp);
    Button technical=ReferenceUi.link(a,"查看来源与详细信息",()->{ReferenceUi.hapticTick(identity);details.run();});
    technical.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,14f);technical.setTypeface(ReferenceUi.TYPE_MEDIUM);ReferenceUi.crisp(technical);
    technical.setTextColor(ReferenceUi.brandBlue());technical.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
    technical.setMinHeight(a.dp(46));technical.setMinimumHeight(a.dp(46));
    technical.setPadding(0,a.dp(10),0,a.dp(4));
    Ui.Icon chev=new Ui.Icon("chevron-right",ReferenceUi.chevronInk());chev.setBounds(0,0,a.dp(14),a.dp(14));
    technical.setCompoundDrawables(null,null,chev,null);
    ReferenceUi.attachPressScale(technical,0.985f);
    identity.addView(technical,new LinearLayout.LayoutParams(-1,-2));

    TextView credit=ReferenceUi.workspaceText(a,"IP 网页查询：ip123.in · 使用当前环境线路",12,ReferenceUi.secondaryInk(),false);
    credit.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,11.5f);
    credit.setPadding(a.dp(6),a.dp(12),a.dp(6),a.dp(6));body.addView(credit);

    View footerSeam=new View(a);
    footerSeam.setBackground(new ReferenceSurfaces.AdaptiveSurface(a,0,0x14111827,0x1cffffff));
    footerSeam.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    addView(footerSeam,new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(ReferenceUi.dpF(a,0.5f)))));
    footer=DesignUi.column(a);
    footer.setBackgroundColor(ReferenceUi.canvasBg());
    footer.setPadding(a.dp(18),a.dp(12),a.dp(18),a.dp(14));
    enterButton=DesignUi.button(a,"继续浏览",true,()->{ReferenceUi.hapticConfirm(footer);enter.run();});
    ReferenceUi.stylePill(enterButton,true,false);
    footer.addView(enterButton,new LinearLayout.LayoutParams(-1,-2));
    addView(footer,new LinearLayout.LayoutParams(-1,-2));
    paletteCanvas=ReferenceUi.canvasBg();
    syncStatusStyle(0);
    post(()->ReferenceUi.staggerReveal(body,28,130));
  }
  TextView label(String text,int size,int color,boolean bold){return ReferenceUi.text(a,text,size,color,bold);}
  LinearLayout card(LinearLayout parent){LinearLayout v=DesignUi.column(a);v.setPadding(a.dp(18),a.dp(16),a.dp(18),a.dp(14));v.setBackground(new ReferenceUi.CardSurfaceDrawable(a,20f));cards.add(v);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=a.dp(12);parent.addView(v,p);return v;}
  void heading(LinearLayout card,String text,Button action){LinearLayout row=DesignUi.row(a);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(0,0,0,a.dp(6));TextView title=ReferenceUi.crisp(ReferenceUi.workspaceText(a,text,15,ReferenceUi.inkPrimary(),true));title.setTypeface(ReferenceUi.TYPE_SEMIBOLD);if(Build.VERSION.SDK_INT>=28)title.setAccessibilityHeading(true);row.addView(title,new LinearLayout.LayoutParams(0,-2,1));if(action!=null)row.addView(action,new LinearLayout.LayoutParams(-2,-2));card.addView(row);}
  private View addSpecDivider(LinearLayout card){
    View rule=ReferenceUi.modalDivider(a,0);
    LinearLayout.LayoutParams rlp=(LinearLayout.LayoutParams)rule.getLayoutParams();
    rlp.setMarginStart(0);rlp.setMarginEnd(0);
    card.addView(rule,rlp);
    return rule;
  }
  private void copyExitIp(){
    if(lastCopyableIp.isEmpty())return;
    try{
      android.content.ClipboardManager cm=(android.content.ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE);
      if(cm!=null){
        cm.setPrimaryClip(android.content.ClipData.newPlainText("出口 IP",lastCopyableIp));
        ReferenceUi.hapticConfirm(copyIpBtn);
        ipCopiedFeedback=true;
        updateCopyIpGlyph();
        removeCallbacks(resetCopyIpIcon);
        postDelayed(resetCopyIpIcon,1600L);
      }
    }catch(RuntimeException ignored){}
  }
  private void updateCopyIpGlyph(){
    if(copyIpBtn instanceof Ui.IconButton){
      Ui.Icon ic=((Ui.IconButton)copyIpBtn).icon;
      ic.name=ipCopiedFeedback?"check":"clipboard";
      ic.color=ipCopiedFeedback?ReferenceUi.greenInk():ReferenceUi.secondaryInk();
      copyIpBtn.setContentDescription(ipCopiedFeedback?"已复制出口 IP":"复制出口 IP");
      copyIpBtn.invalidate();
    }
  }
  @Override protected void onDetachedFromWindow(){
    removeCallbacks(resetCopyIpIcon);
    super.onDetachedFromWindow();
  }
  TextView row(LinearLayout card,String title,String value,boolean divider,boolean monoValue){
    if(divider)addSpecDivider(card);
    LinearLayout row=DesignUi.row(a);row.setGravity(Gravity.TOP);row.setPadding(0,a.dp(10),0,a.dp(10));
    TextView name=ReferenceUi.workspaceText(a,title,12,ReferenceUi.specKeyInk(),false);
    name.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,12.5f);
    row.addView(name,new LinearLayout.LayoutParams(a.dp(86),-2));
    TextView text=ReferenceUi.workspaceText(a,value,13,ReferenceUi.inkPrimary(),false);
    if(monoValue)ReferenceUi.mono(text);else{text.setTypeface(ReferenceUi.TYPE_MEDIUM);ReferenceUi.tabular(text);}
    row.addView(text,new LinearLayout.LayoutParams(0,-2,1));card.addView(row);return text;
  }
  private void syncStatusStyle(int tone){
    if(lastTone==tone&&paletteCanvas==ReferenceUi.canvasBg())return;
    lastTone=tone;
    int ink=tone==2?ReferenceUi.greenInk():tone==1?ReferenceUi.brandBlue():ReferenceUi.secondaryInk();
    statusDot.setImageDrawable(new ReferenceUi.HaloDotDrawable(a,ink));
    connection.setTextColor(ink);
    statusPill.setBackground(tone==2
        ?new ReferenceUi.AdaptiveSurface(a,999,0xffedf9f2,0xff162922,0x240f7344,0x3434d38b)
        :tone==1
            ?new ReferenceUi.AdaptiveSurface(a,999,0xffeef4ff,0xff1a2436,0x240067d8,0x346da4ff)
            :new ReferenceUi.AdaptiveSurface(a,999,0xfff2f3f7,0xff232732,0x18111827,0x22ffffff));
  }
  private void styleHeroActions(){
    ReferenceUi.stylePill(check,false,false);ReferenceUi.styleDualButton(check);
    check.setMinHeight(a.dp(44));check.setMinimumHeight(a.dp(44));
    ReferenceUi.stylePill(query,false,false);ReferenceUi.styleDualButton(query);
    query.setTextColor(ReferenceUi.brandBlue());
    query.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    ReferenceSurfaces.AdaptiveSurface tint=new ReferenceSurfaces.AdaptiveSurface(a,12,0xffeef4ff,0xff1b2638,0x280067d8,0x3d6da4ff);
    query.setBackground(new android.graphics.drawable.RippleDrawable(
        android.content.res.ColorStateList.valueOf(ReferenceUi.tone(0x160067d8,0x286da4ff)),
        tint,new ReferenceSurfaces.AdaptiveSurface(a,12,Color.WHITE,Color.WHITE)));
    query.setMinHeight(a.dp(44));query.setMinimumHeight(a.dp(44));
  }
  private void styleAuditPill(){
    ReferenceUi.stylePill(audit,false,false);
    audit.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,12.5f);
    audit.setMinHeight(a.dp(34));audit.setMinimumHeight(a.dp(34));
    audit.setPadding(a.dp(12),a.dp(4),a.dp(12),a.dp(4));
    ReferenceSurfaces.AdaptiveSurface pill=new ReferenceSurfaces.AdaptiveSurface(a,999,0xffeef0f4,0xff272c37,0x18111827,0x26ffffff);
    audit.setBackground(new android.graphics.drawable.RippleDrawable(
        android.content.res.ColorStateList.valueOf(ReferenceUi.tone(0x12111827,0x20ffffff)),
        pill,new ReferenceSurfaces.AdaptiveSurface(a,999,Color.WHITE,Color.WHITE)));
  }
  static void update(TextView view,String value){if(!TextUtils.equals(view.getText(),value))view.setText(value);}
  private void updateAnimated(TextView view,String value){
    if(TextUtils.equals(view.getText(),value))return;
    boolean hadText=view.getText()!=null&&view.getText().length()>0;
    view.setText(value);
    if(hadText&&view.isLaidOut()&&ReferenceUi.animationsEnabled()){
      view.animate().cancel();
      view.setAlpha(0.35f);view.setTranslationY(a.dp(3));
      view.animate().alpha(1f).translationY(0f).setDuration(200).setInterpolator(ReferenceUi.SPRING_OUT).start();
    }
  }
  void render(EnvironmentOverviewInfo.Snapshot v,JSONObject metadata){
    metrics.update(String.format(Locale.ROOT,"%02d",slot+1),v.verified?"通过":v.checking?"检测中":"待核验",
        v.fingerprintConfigured?"就绪":"待确认");
    if(paletteCanvas!=ReferenceUi.canvasBg()){
      paletteCanvas=ReferenceUi.canvasBg();
      setBackgroundColor(ReferenceUi.canvasBg());
      footer.setBackgroundColor(ReferenceUi.canvasBg());
      styleHeroActions();
      styleAuditPill();
      ReferenceUi.stylePill(enterButton,true,false);
      updateCopyIpGlyph();
      lastTone=-99;
      invalidate();
    }
    syncStatusStyle(v.connected?2:v.checking?1:0);
    update(clock,TimeZone.getDefault().getID()+"  "+new SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.getDefault()).format(new Date())+" · 设备时间");
    update(connection,v.connected?"线路已连接":v.checking?"正在检测":"尚未核验");
    updateAnimated(region,v.region.isEmpty()?(v.checking?"正在检测出口地区…":"地区未取得"):v.region+(v.regionSource.isEmpty()?"":" · "+v.regionSource));
    update(flag,flag(v.regionCode,v.region));
    updateAnimated(ip,"IP："+v.ipValue);
    lastCopyableIp=v.ip==null?"":v.ip.trim();
    int copyVis=lastCopyableIp.isEmpty()?View.GONE:View.VISIBLE;
    if(copyIpBtn.getVisibility()!=copyVis){copyIpBtn.setVisibility(copyVis);updateCopyIpGlyph();}
    update(source,v.ip.isEmpty()?(v.checking?v.connection:"尚未取得当前线路核验结果"):(v.verified?"已核验":"上次查询")+" · "+v.ipTime+(v.ipSource.isEmpty()?"":"\n"+v.ipSource));
    update(homePage,BrowserHomePresets.summary(BrowserPreferences.home(Profiles.context(a,slot)),BrowserPreferences.customHomeSites(a)));
    String cleanNotes=metadata==null||metadata.optString("notes").trim().isEmpty()?"":EnvironmentOverviewInfo.clean(metadata.optString("notes"));
    String cleanGroup=metadata==null||metadata.optString("group").trim().isEmpty()?"":EnvironmentOverviewInfo.clean(metadata.optString("group"));
    int notesVis=cleanNotes.isEmpty()?View.GONE:View.VISIBLE;
    notesDivider.setVisibility(notesVis);notesRow.setVisibility(notesVis);
    if(!cleanNotes.isEmpty())update(notes,cleanNotes);
    int groupVis=cleanGroup.isEmpty()?View.GONE:View.VISIBLE;
    groupDivider.setVisibility(groupVis);groupRow.setVisibility(groupVis);
    if(!cleanGroup.isEmpty())update(group,cleanGroup);
    update(progress,v.connection);
    update(browser,v.browser);update(language,v.language);update(zone,v.zone);update(agent,v.agent);
  }
  static String flag(String region){return flag("",region);}
  static String flag(String code,String region){
    String iso=code!=null&&!code.isEmpty()?code:NetworkCountryHint.code(region);
    String f=NetworkCountryHint.flag(iso);
    if(!f.isEmpty())return f;
    String[] places={"日本","香港","台湾","新加坡","美国","英国","德国","法国","韩国","加拿大","澳大利亚","荷兰"},flags={"🇯🇵","🇭🇰","🇹🇼","🇸🇬","🇺🇸","🇬🇧","🇩🇪","🇫🇷","🇰🇷","🇨🇦","🇦🇺","🇳🇱"};
    if(region!=null)for(int i=0;i<places.length;i++)if(region.contains(places[i]))return flags[i];
    return "◎";
  }
  static final class Globe extends Drawable {
    final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);final RectF oval=new RectF();
    @Override public void draw(Canvas c){
      Rect b=getBounds();
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth(Math.max(1,b.width()/210f));
      paint.setColor(ReferenceUi.brandAccent());
      paint.setAlpha(AppAppearance.dark()?34:22);
      float x=b.centerX(),y=b.centerY(),rx=b.width()*.47f,ry=b.height()*.44f;
      int save=c.save();
      c.rotate(-22,x,y);
      oval.set(x-rx,y-ry,x+rx,y+ry);
      c.drawOval(oval,paint);
      for(int i=1;i<4;i++){
        float scale=i/4f;
        oval.set(x-rx*scale,y-ry,x+rx*scale,y+ry);
        c.drawOval(oval,paint);
      }
      for(int i=-2;i<=2;i++){
        float yy=y+i*ry/3;
        float xr=rx*(float)Math.sqrt(1-(yy-y)*(yy-y)/(ry*ry));
        c.drawLine(x-xr,yy,x+xr,yy,paint);
      }
      c.restoreToCount(save);
    }
    @Override public void setAlpha(int a){}@Override public void setColorFilter(ColorFilter f){}@Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }
}
