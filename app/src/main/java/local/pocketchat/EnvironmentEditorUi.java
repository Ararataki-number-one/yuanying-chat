package local.pocketchat;

import android.app.*;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import java.io.IOException;
import android.text.*;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.*;
import org.json.*;
import java.util.*;

/** One editor owns profile identity, browser policy and preferences. Network connects separately. */
final class EnvironmentEditorUi {
  static final int BASIC=0, NETWORK=1, BROWSER=2, PREFERENCES=3;
  static final String[] SECTIONS={"基本信息","网络配置","指纹浏览","使用偏好"};

  static JSONObject current(MainActivity a){
    JSONObject values=AppPrefs.values(a),meta=ProfileCatalog.get(a).item(Profiles.slot(a));
    try{
      values.put("name",meta.optString("name"));values.put("group",meta.optString("group"));values.put("notes",meta.optString("notes"));values.put("desktopSite",meta.optBoolean("desktopSite"));
    }catch(JSONException ignored){}
    return values;
  }
  static void returnToList(MainActivity a){if(a.getIntent().getBooleanExtra("returnToEnvironmentList",false)){a.getIntent().removeExtra("returnToEnvironmentList");a.startActivity(new android.content.Intent(a,WindowHomeActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK|android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));}}
  static void show(MainActivity a){editTab(a,BASIC);}
  static void editTab(MainActivity a,int tab){
    EnvironmentSpec.Identity expected=editorIdentity(a);
    if(expected==null){unavailable(a);returnToList(a);return;}
    ProfileCatalog catalog=ProfileCatalog.get(a);
    JSONObject draft=J.parse(catalog.item(expected.slot).optString("draft"));
    if(draft.length()>0){
      ReferenceUi.Modal prompt=new ReferenceUi.Modal(a,"有未应用的环境草稿");
      prompt.body.addView(ReferenceUi.modalWarning(a,"file","检测到尚未应用的草稿","继续编辑可恢复上次填写的内容；草稿不会改变运行中的环境。"),new LinearLayout.LayoutParams(-1,-2));
      LinearLayout secondaryCard=ReferenceUi.modalActionCard(a);
      ReferenceUi.modalRowAction(secondaryCard,"new","编辑已保存配置",false,()->{prompt.dismiss();edit(a,current(a),tab,expected,false);});
      LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,-2);sp.topMargin=a.dp(10);
      prompt.body.addView(secondaryCard,sp);
      prompt.cancel=()->{prompt.dismiss();returnToList(a);};
      prompt.buttons("取消",prompt.cancel,"继续草稿",()->{prompt.dismiss();edit(a,draft,tab,expected,true);});
      prompt.show();
    }else edit(a,current(a),tab,expected,false);
  }
  static void edit(MainActivity a,JSONObject value){edit(a,value,BASIC,editorIdentity(a),false);}
  static void edit(MainActivity a,JSONObject initial,int tab,EnvironmentSpec.Identity identity){edit(a,initial,tab,identity,false);}

  private static int tone(int light,int dark){return AppAppearance.dark()?dark:light;}
  private static int appleBlue(){return ReferenceUi.brandBlue();}
  private static int appleRedText(){return ReferenceUi.redInk();}
  private static int appleGreenText(){return ReferenceUi.greenInk();}
  private static int appleSecondary(){return ReferenceUi.secondaryInk();}
  private static int appleChevron(){return ReferenceUi.chevronInk();}

  private static final class AppleSurface extends Drawable {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF face=new RectF(),edge=new RectF();
    private final float density,radiusDp;
    private final int lightFill,darkFill,lightRim,darkRim;
    AppleSurface(Context c,float radiusDp,int lightFill,int darkFill,int lightRim,int darkRim){
      density=c.getResources().getDisplayMetrics().density;this.radiusDp=radiusDp;
      this.lightFill=lightFill;this.darkFill=darkFill;this.lightRim=lightRim;this.darkRim=darkRim;
    }
    AppleSurface(Context c,float radiusDp,int lightFill,int darkFill){this(c,radiusDp,lightFill,darkFill,0,0);}
    @Override protected void onBoundsChange(Rect b){face.set(b);edge.set(face);edge.inset(.28f*density,.28f*density);}
    @Override public void draw(Canvas canvas){
      if(face.isEmpty())return;
      boolean dark=AppAppearance.dark();
      float r=Math.min(radiusDp*density,Math.min(face.width(),face.height())*.5f);
      paint.setStyle(Paint.Style.FILL);paint.setColor(dark?darkFill:lightFill);
      canvas.drawRoundRect(face,r,r,paint);
      int rim=dark?darkRim:lightRim;
      if(rim!=0){
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(.55f*density);paint.setColor(rim);
        canvas.drawRoundRect(edge,Math.max(0f,r-.28f*density),Math.max(0f,r-.28f*density),paint);
      }
    }
    @Override public void setAlpha(int a){paint.setAlpha(a);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter f){paint.setColorFilter(f);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }

  private static void appleSection(LinearLayout parent,String title){
    Context c=parent.getContext();
    TextView h=new TextView(c);h.setText(title);h.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,12f);
    h.setTypeface(ReferenceUi.TYPE_SEMIBOLD);h.setLetterSpacing(0.045f);h.setTextColor(tone(0xff4e535e,0xff949ba8));ReferenceUi.crisp(h);
    h.setPadding(DesignUi.dp(c,16),DesignUi.dp(c,parent.getChildCount()==0?6:20),DesignUi.dp(c,16),DesignUi.dp(c,6));
    if(Build.VERSION.SDK_INT>=28)h.setAccessibilityHeading(true);
    parent.addView(h,new LinearLayout.LayoutParams(-1,-2));
  }

  private static void polishSettingsGroup(LinearLayout group){
    group.setElevation(0f);
    group.setBackground(new ReferenceUi.CardSurfaceDrawable(group.getContext(),20f));
    group.setClipToOutline(true);
  }

  private static int glyphInk(String glyph){
    switch(glyph){
      case "browser": return appleBlue();
      case "shield": return appleGreenText();
      default: return tone(0xff565b66,0xffa4aab6);
    }
  }
  private static Drawable glyphTile(Context c,String glyph){
    switch(glyph){
      case "browser": return new AppleSurface(c,9,0xffeef4ff,0xff1b2638,0x200067d8,0x336da4ff);
      case "shield": return new AppleSurface(c,9,0xfff1fbf5,0xff13221c,0x240f7344,0x3334d38b);
      default: return new AppleSurface(c,9,0xfff4f5f8,0xff232732,0x12111827,0x1affffff);
    }
  }

  private static void polishRowIcon(LinearLayout group,String glyph){
    View last=group.getChildAt(group.getChildCount()-1);
    if(!(last instanceof android.view.ViewGroup))return;
    android.view.ViewGroup row=(android.view.ViewGroup)last;
    View first=row.getChildAt(0);
    if(first instanceof ImageView){
      ImageView icon=(ImageView)first;
      Context c=icon.getContext();
      Drawable tile=glyphTile(c,glyph);
      int sz=DesignUi.dp(c,tile!=null?32:22),pad=DesignUi.dp(c,tile!=null?6:1);
      icon.setLayoutParams(new LinearLayout.LayoutParams(sz,sz));
      icon.setPadding(pad,pad,pad,pad);
      icon.setImageDrawable(new Ui.Icon(glyph,glyphInk(glyph)));
      icon.setBackground(tile);
    }
    View tail=row.getChildAt(row.getChildCount()-1);
    if(tail instanceof ImageView&&tail!=first){
      ((ImageView)tail).setImageDrawable(new Ui.Icon("chevron-right",appleChevron()));
    }
  }

  private static LinearLayout editorCard(Context context){
    LinearLayout card=DesignUi.card(context);
    card.setElevation(0f);
    card.setBackground(new ReferenceUi.CardSurfaceDrawable(context,20f));
    card.setClipToOutline(true);
    return card;
  }

  private static void appleFooterNote(LinearLayout parent,String text){
    Context c=parent.getContext();
    TextView note=ReferenceUi.prose(ReferenceUi.workspaceText(c,text,ReferenceUi.SECONDARY_SIZE,appleSecondary(),false));
    note.setTypeface(ReferenceUi.TYPE_REGULAR);
    note.setPadding(DesignUi.dp(c,16),DesignUi.dp(c,8),DesignUi.dp(c,16),0);
    parent.addView(note,new LinearLayout.LayoutParams(-1,-2));
  }

  private static void styleAppleSwitch(Switch option){ReferenceUi.styleSwitch(option);}

  private static Button solidPrimary(Context context,String label,Runnable run){
    Button button=DesignUi.button(context,label,true,()->{});
    button.setOnClickListener(v->{ReferenceUi.hapticClick(v);run.run();});
    button.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,14.5f);
    button.setTypeface(ReferenceUi.TYPE_SEMIBOLD);button.setLetterSpacing(0.015f);ReferenceUi.crisp(button);
    button.setTag(ReferenceControls.HOROLOGY_PRIMARY_PILL_TAG,Boolean.TRUE);
    button.setTextColor(ReferenceUi.primaryOnSolid());
    Drawable face=new AppleSurface(context,14,0xff16171a,0xfff6f7f9,0x16ffffff,0x18000000);
    button.setBackground(new RippleDrawable(
        ColorStateList.valueOf(tone(0x24ffffff,0x1a000000)),face,DesignUi.surface(context,Color.WHITE,14,Color.TRANSPARENT)));
    ReferenceUi.attachPressScale(button,0.96f);
    return button;
  }

  private static Button softPrimary(Context context,String label,Runnable run){
    Button button=DesignUi.button(context,label,false,()->{});
    button.setOnClickListener(v->{ReferenceUi.hapticClick(v);run.run();});
    button.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,14.5f);
    button.setTypeface(ReferenceUi.TYPE_SEMIBOLD);button.setLetterSpacing(0.015f);ReferenceUi.crisp(button);
    button.setTextColor(appleBlue());
    Drawable face=new AppleSurface(context,12,0xffeef0f4,0xff272c37,0x18111827,0x26ffffff);
    button.setBackground(new RippleDrawable(ColorStateList.valueOf(tone(0x12111827,0x20ffffff)),face,
        DesignUi.surface(context,Color.WHITE,12,Color.TRANSPARENT)));
    ReferenceUi.attachPressScale(button,0.96f);
    return button;
  }

  private static void cardDivider(LinearLayout parent,int topDp){
    Context context=parent.getContext();
    View line=new View(context);
    line.setBackground(new AppleSurface(context,0,0x14111827,0x18ffffff));
    line.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(ReferenceUi.dpF(context,0.5f))));
    if(topDp>0)params.topMargin=DesignUi.dp(context,topDp);
    parent.addView(line,params);
  }

  private static EditText countedInput(LinearLayout form,String title,boolean required,String value,String hint,int limit){
    Context context=form.getContext();
    boolean first=form.getChildCount()==0;
    EditText input=DesignUi.input(form,title,value,hint);
    input.setBackground(new ReferenceUi.FieldWell(context));
    input.setPadding(DesignUi.dp(context,14),DesignUi.dp(context,11),DesignUi.dp(context,14),DesignUi.dp(context,11));
    input.setMinHeight(DesignUi.dp(context,46));
    input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(limit)});
    int labelIndex=form.indexOfChild(input)-1;
    TextView label=(TextView)form.getChildAt(labelIndex);
    int top=first?0:DesignUi.dp(context,16);
    label.setPadding(0,0,0,0);
    label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,13f);
    label.setTextColor(appleSecondary());
    label.setTypeface(ReferenceUi.TYPE_SEMIBOLD);label.setLetterSpacing(0.015f);
    ReferenceUi.crisp(label);
    if(input.getId()==View.NO_ID)input.setId(View.generateViewId());
    label.setLabelFor(input.getId());
    LinearLayout left=DesignUi.row(context);
    form.removeViewAt(labelIndex);
    left.addView(label,new LinearLayout.LayoutParams(-2,-2));
    if(required){
      TextView tag=new TextView(context);tag.setText("必填");tag.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,11f);
      tag.setTypeface(ReferenceUi.TYPE_SEMIBOLD);tag.setLetterSpacing(0.025f);tag.setTextColor(appleBlue());ReferenceUi.crisp(tag);
      tag.setPadding(DesignUi.dp(context,6),DesignUi.dp(context,2),DesignUi.dp(context,6),DesignUi.dp(context,2));
      tag.setBackground(new AppleSurface(context,7,0xffeef4ff,0xff1b2638));
      LinearLayout.LayoutParams tagLayout=new LinearLayout.LayoutParams(-2,-2);
      tagLayout.setMarginStart(DesignUi.dp(context,6));
      left.addView(tag,tagLayout);
    }
    TextView count=ReferenceUi.mono(ReferenceUi.crisp(ReferenceUi.workspaceText(context,"",ReferenceUi.SECONDARY_SIZE,appleSecondary(),false)));
    count.setFontFeatureSettings("tnum");
    count.setPaddingRelative(DesignUi.dp(context,8),0,0,0);
    count.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout heading=DesignUi.row(context);
    heading.setPadding(DesignUi.dp(context,2),top,DesignUi.dp(context,2),DesignUi.dp(context,7));
    heading.addView(left,new LinearLayout.LayoutParams(0,-2,1));
    heading.addView(count,new LinearLayout.LayoutParams(-2,-2));
    form.addView(heading,labelIndex,new LinearLayout.LayoutParams(-1,-2));
    count.setText(context.getString(R.string.secondary_character_count,input.length(),limit));
    input.addTextChangedListener(new TextWatcher(){
      @Override public void beforeTextChanged(CharSequence text,int start,int count,int after){}
      @Override public void onTextChanged(CharSequence text,int start,int before,int count){}
      @Override public void afterTextChanged(Editable text){count.setText(context.getString(R.string.secondary_character_count,text.length(),limit));}
    });
    return input;
  }

  private static void addGroupShortcuts(LinearLayout form,EditText group){
    Context context=form.getContext();
    LinearLayout row=DesignUi.row(context);
    row.setPadding(0,DesignUi.dp(context,4),0,0);
    String[] labels={"工作","个人","清空分组"};
    String[] values={"工作","个人",""};
    Button[] shortcuts=new Button[labels.length];
    for(int i=0;i<labels.length;i++){
      String value=values[i];
      boolean clearAction=value.isEmpty();
      Button shortcut=ReferenceUi.link(context,labels[i],()->{
        ReferenceUi.hapticTick(group);
        group.setText(value);
        group.setSelection(group.length());
      });
      shortcut.setContentDescription(clearAction?"清空当前分组输入":"填入分组 "+value);
      shortcut.setTextSize(ReferenceUi.ACTION_SIZE);
      ReferenceUi.readable(shortcut);
      shortcut.setGravity(Gravity.CENTER);
      shortcut.setMinWidth(0);shortcut.setMinimumWidth(0);
      shortcut.setMinHeight(DesignUi.dp(context,44));
      shortcut.setMinimumHeight(DesignUi.dp(context,44));
      if(clearAction){
        shortcut.setPadding(DesignUi.dp(context,6),0,DesignUi.dp(context,2),0);
        row.addView(new View(context),new LinearLayout.LayoutParams(0,1,1));
        row.addView(shortcut,new LinearLayout.LayoutParams(-2,-2));
      }else{
        shortcut.setPadding(DesignUi.dp(context,13),0,DesignUi.dp(context,13),0);
        LinearLayout.LayoutParams chipLayout=new LinearLayout.LayoutParams(-2,-2);
        if(i>0)chipLayout.setMarginStart(DesignUi.dp(context,8));
        row.addView(shortcut,chipLayout);
      }
      ReferenceUi.attachPressScale(shortcut,0.94f);
      shortcuts[i]=shortcut;
    }

    Runnable updateSelection=()->{
      String current=group.getText().toString();
      for(int i=0;i<shortcuts.length;i++){
        Button shortcut=shortcuts[i];
        boolean clearAction=values[i].isEmpty();
        if(clearAction){
          boolean hasGroup=!current.isEmpty();
          shortcut.setSelected(false);
          shortcut.setEnabled(hasGroup);
          shortcut.setTextColor(hasGroup?appleRedText():appleSecondary());
          shortcut.setAlpha(hasGroup?1f:0.65f);
          continue;
        }
        boolean selected=values[i].equals(current);
        shortcut.setSelected(selected);
        shortcut.setTextColor(selected?appleBlue():ReferenceUi.inkPrimary());
        shortcut.setTypeface(selected?ReferenceUi.TYPE_SEMIBOLD:ReferenceUi.TYPE_MEDIUM);
        shortcut.setLetterSpacing(0.015f);ReferenceUi.crisp(shortcut);
        Drawable face=selected
            ?new AppleSurface(context,7,0xffeef4ff,0xff1b2638,0x280067d8,0x3d6da4ff)
            :new AppleSurface(context,7,0xfff6f7f9,0xff232732,0x12111827,0x18ffffff);
        int vInset=DesignUi.dp(context,7);
        shortcut.setBackground(new AppAppearance.GlassRipple(
            new InsetDrawable(face,0,vInset,0,vInset),
            new InsetDrawable(DesignUi.surface(context,Color.WHITE,7,Color.TRANSPARENT),0,vInset,0,vInset)));
        shortcut.setPadding(DesignUi.dp(context,13),0,DesignUi.dp(context,13),0);
      }
    };
    updateSelection.run();
    group.addTextChangedListener(new TextWatcher(){
      @Override public void beforeTextChanged(CharSequence text,int start,int count,int after){}
      @Override public void onTextChanged(CharSequence text,int start,int before,int count){}
      @Override public void afterTextChanged(Editable text){updateSelection.run();}
    });
    LinearLayout.LayoutParams layout=new LinearLayout.LayoutParams(-1,-2);
    form.addView(row,layout);
  }

  private static LinearLayout editorBody(MainActivity a,LinearLayout root,Runnable back){
    root.setClipChildren(false);root.setClipToPadding(false);
    root.setBackgroundColor(ReferenceUi.canvasBg());
    LinearLayout body=DesignUi.column(a);
    body.setPadding(a.dp(16),a.dp(4),a.dp(16),a.dp(98));
    ScrollView scroll=new ScrollView(a);
    scroll.setFillViewport(true);
    scroll.setClipToPadding(false);
    NativeControls.prepare(scroll);
    scroll.addView(body,new ScrollView.LayoutParams(-1,-2));
    FrameLayout header=ReferenceUi.horologyHeader(a,"编辑 · "+Profiles.display(a,Profiles.slot(a)),
        "名称、网络、指纹与使用偏好",back,scroll);
    root.addView(header,new LinearLayout.LayoutParams(-1,-2));
    FrameLayout viewport=new FrameLayout(a);
    viewport.setClipChildren(true);viewport.setClipToPadding(true);
    viewport.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
    FrameLayout stage=new FrameLayout(a);
    stage.setClipChildren(false);stage.setClipToPadding(false);
    stage.addView(viewport,new FrameLayout.LayoutParams(-1,-1));
    root.addView(stage,new LinearLayout.LayoutParams(-1,0,1));
    return body;
  }

  static void edit(MainActivity a,JSONObject initial,int tab,EnvironmentSpec.Identity identity,boolean fromDraft){
    // Old drafts may lack newly introduced metadata; inherit its current value.
    if(!editorCurrent(a,identity)){unavailable(a);returnToList(a);return;}
    JSONObject existing=current(a);final Runnable[] exit={null};final boolean[] saving={false},dialogClosed={false};final Dialog dialog=new ThemedDialog(a,AppAppearance.theme()){@Override public void onBackPressed(){if(exit[0]!=null)exit[0].run();else super.onBackPressed();}};
    final EnvironmentFingerprintFormUi.State fpState=EnvironmentFingerprintFormUi.State.createDefault(existing.optBoolean("desktopSite"));
    final String legacyPlaintextCookies=fromDraft?initial.optString("cookiesText","").trim():"";
    fpState.cookiesText=legacyPlaintextCookies;
    final ChromiumFingerprintStore.State[] fpLoaded={null};
    final String[] fpBaselineSpec={""};
    final String[] initialCookiesRef={legacyPlaintextCookies};
    final boolean[] cookiesUserTouched={false};
    LinearLayout root=DesignUi.screen(a),outer=editorBody(a,root,()->{if(exit[0]!=null)exit[0].run();});
    root.setFocusableInTouchMode(true);
    LinearLayout tabs=DesignUi.column(a);outer.addView(tabs);
    LinearLayout basic=DesignUi.column(a),network=DesignUi.column(a),browser=DesignUi.column(a),preferences=DesignUi.column(a);
    FrameLayoutHost host=new FrameLayoutHost(a,basic,network,browser,preferences);outer.addView(host);

    LinearLayout info=editorCard(a);
    info.setPadding(a.dp(16),a.dp(16),a.dp(16),a.dp(16));
    EditText name=countedInput(info,"环境名称",true,initial.optString("name",existing.optString("name")),"例如：工作账号",24);
    EditText group=countedInput(info,"分组",false,initial.optString("group",existing.optString("group")),"留空为未分组",12);
    addGroupShortcuts(info,group);
    EditText notes=countedInput(info,"备注",false,initial.optString("notes",existing.optString("notes")),"用途说明",120);
    notes.setSingleLine(false);
    notes.setMinLines(3);
    notes.setMaxLines(4);
    notes.setGravity(Gravity.TOP|Gravity.START);
    ReferenceUi.readable(notes);
    DesignUi.addCard(basic,info);
    final boolean[] populatingDraftCookies={false};
    final EditText cookiesInput=EnvironmentFingerprintFormUi.renderCookiesSection(a,basic,fpState,()->{
      if(!populatingDraftCookies[0])cookiesUserTouched[0]=true;
    });

    appleSection(network,"当前环境线路");
    LinearLayout net=editorCard(a);
    net.setPadding(a.dp(16),a.dp(14),a.dp(16),a.dp(16));
    LinearLayout modeRow=DesignUi.row(a);modeRow.setGravity(Gravity.CENTER_VERTICAL);
    TextView modeKey=ReferenceUi.crisp(ReferenceUi.workspaceText(a,"网络方式",ReferenceUi.SECONDARY_SIZE,appleSecondary(),false));
    TextView modeVal=ReferenceUi.crisp(ReferenceUi.workspaceText(a,DesignNetworkUi.mode(a),15,ReferenceUi.inkPrimary(),true));
    modeVal.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    modeRow.addView(modeKey,new LinearLayout.LayoutParams(0,-2,1));
    modeRow.addView(modeVal,new LinearLayout.LayoutParams(-2,-2));
    net.addView(modeRow,new LinearLayout.LayoutParams(-1,-2));
    EnvironmentOverviewInfo.Snapshot route=EnvironmentOverviewInfo.read(a,identity);
    ReferenceUi.StatusStrip status=new ReferenceUi.StatusStrip(a,
        route.connected?appleGreenText():ReferenceUi.amberInk(),route.connection);
    LinearLayout.LayoutParams statusParams=new LinearLayout.LayoutParams(-1,-2);
    statusParams.topMargin=a.dp(10);
    net.addView(status.view,statusParams);
    SharedPreferences routePrefs=Profiles.context(a,identity.slot).getSharedPreferences("chat",0);
    String configuredProxy=routePrefs.getString("proxy","");
    if(!"internal".equals(routePrefs.getString("networkMode","external"))&&ChromiumRuntime.validProxy(configuredProxy)){
      cardDivider(net,10);
      LinearLayout proxyRow=DesignUi.row(a);proxyRow.setGravity(Gravity.CENTER_VERTICAL);
      proxyRow.setPadding(0,a.dp(10),0,0);
      TextView proxyKey=ReferenceUi.crisp(ReferenceUi.workspaceText(a,"代理地址",ReferenceUi.SECONDARY_SIZE,appleSecondary(),false));
      TextView proxyVal=ReferenceUi.mono(ReferenceUi.crisp(ReferenceUi.workspaceText(a,configuredProxy,13,ReferenceUi.inkPrimary(),false)));
      proxyVal.setGravity(Gravity.END);proxyVal.setMaxLines(2);
      proxyRow.addView(proxyKey,new LinearLayout.LayoutParams(-2,-2));
      LinearLayout.LayoutParams pvp=new LinearLayout.LayoutParams(0,-2,1);pvp.setMarginStart(a.dp(12));
      proxyRow.addView(proxyVal,pvp);
      net.addView(proxyRow,new LinearLayout.LayoutParams(-1,-2));
    }
    DesignUi.addCard(network,net);
    LinearLayout netNote=ReferenceUi.modalInfo(a,"shield","按环境独立保存线路","每个环境独立保存网络方式与代理凭据，修改本环境线路不会影响其他窗口或手机全局网络。");
    LinearLayout.LayoutParams netNoteParams=new LinearLayout.LayoutParams(-1,-2);
    netNoteParams.topMargin=a.dp(12);
    network.addView(netNote,netNoteParams);

    LinearLayout kernelCard=SettingsWorkspaceStyle.group(a);
    polishSettingsGroup(kernelCard);
    String currentHomeLabel=BrowserPreferences.homeLabel(a);
    SettingsWorkspaceStyle.row(a,kernelCard,"浏览器与首页","当前主页："+currentHomeLabel+" · 支持反重力、ChatGPT、Claude、Gemini 与自定义","browser",()->BrowserSettingsUi.show(a));
    polishRowIcon(kernelCard,"browser");
    DesignUi.addCard(browser,kernelCard);

    LinearLayout fpContainer=DesignUi.column(a);
    LinearLayout.LayoutParams fpLp=new LinearLayout.LayoutParams(-1,-2);
    fpLp.topMargin=a.dp(12);
    browser.addView(fpContainer,fpLp);
    TextView fpLoading=ReferenceUi.crisp(ReferenceUi.workspaceText(a,"正在读取当前环境指纹配置…",ReferenceUi.SECONDARY_SIZE,appleSecondary(),false));
    fpLoading.setPadding(a.dp(16),a.dp(14),a.dp(16),a.dp(14));
    LinearLayout fpLoadCard=editorCard(a);
    fpLoadCard.addView(fpLoading,new LinearLayout.LayoutParams(-1,-2));
    fpContainer.addView(fpLoadCard,new LinearLayout.LayoutParams(-1,-2));

    Runnable[] loadFingerprint={null};
    loadFingerprint[0]=()->new Thread(()->{
      ChromiumFingerprintStore.State loaded=null;
      String loadedDraftCookies="";
      String loadedDraftSeed="";
      String err="";
      try{
        Context envCtx=Profiles.context(a,identity.slot);
        loaded=ChromiumFingerprintStore.load(envCtx);
        if(fromDraft){
          loadedDraftCookies=EnvironmentBundleManager.loadEditorDraftCookies(envCtx);
          loadedDraftSeed=EnvironmentBundleManager.loadEditorDraftSeed(envCtx);
          // Migrate any legacy plaintext cookiesText out of SQLite into encrypted SecretStore.
          if(initial.has("cookiesText")){
            try{
              if(loadedDraftCookies.isEmpty()&&!legacyPlaintextCookies.isEmpty()){
                EnvironmentBundleManager.saveEditorDraftSecrets(envCtx,legacyPlaintextCookies,loadedDraftSeed);
                loadedDraftCookies=legacyPlaintextCookies;
              }
              ProfileCatalog catalog=ProfileCatalog.get(a);
              catalog.withIdentity(identity,()->{
                JSONObject curDraft=J.parse(catalog.item(identity.slot).optString("draft"));
                if(curDraft.has("cookiesText")){
                  curDraft.remove("cookiesText");
                  catalog.draft(identity.slot,curDraft);
                }
                return null;
              });
            }catch(Exception ignored){}
          }
        }
      }catch(Exception ex){
        err=ex.getMessage()==null?"读取指纹配置失败":ex.getMessage();
      }
      ChromiumFingerprintStore.State res=loaded;
      String draftCookies=loadedDraftCookies;
      String draftSeed=loadedDraftSeed;
      String fail=err;
      a.handler.post(()->{
        if(a.isDestroyed()||a.isFinishing()||dialogClosed[0])return;
        if(fromDraft&&!draftCookies.isEmpty()&&!cookiesUserTouched[0]&&cookiesInput!=null){
          populatingDraftCookies[0]=true;
          try{
            cookiesInput.setText(draftCookies);
            initialCookiesRef[0]=draftCookies;
          }finally{
            populatingDraftCookies[0]=false;
          }
        }
        fpContainer.removeAllViews();
        if(res==null){
          LinearLayout errCard=ReferenceUi.modalWarning(a,"shield","暂无法读取指纹配置",fail);
          fpContainer.addView(errCard,new LinearLayout.LayoutParams(-1,-2));
          Button retry=softPrimary(a,"重试读取",()->loadFingerprint[0].run());
          LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,-2);rp.topMargin=a.dp(10);
          fpContainer.addView(retry,rp);
          return;
        }
        fpLoaded[0]=res;
        ChromiumFingerprintSpec diskSpec=ChromiumFingerprintSpec.from(res.spec());
        fpBaselineSpec[0]=diskSpec.json().toString();
        fpState.applyLoaded(diskSpec,res.seed);
        JSONObject draftFp=fromDraft?initial.optJSONObject("fingerprintSpec"):null;
        if(draftFp!=null){
          try{
            fpState.applyLoaded(ChromiumFingerprintSpec.from(draftFp),res.seed);
          }catch(Exception ignored){}
        }
        if(fromDraft&&!draftSeed.isEmpty()&&!draftSeed.equals(res.seed)){
          fpState.seed=draftSeed;
          fpState.seedRotated=true;
        }
        EnvironmentFingerprintFormUi.renderFingerprintControls(a,fpContainer,fpState,null);
      });
    },"env-editor-fp-load").start();
    loadFingerprint[0].run();

    appleSection(preferences,"下载与存储");
    LinearLayout storageOptions=editorCard(a);
    storageOptions.setPadding(a.dp(16),a.dp(4),a.dp(16),a.dp(4));
    Map<String,Switch> options=new LinkedHashMap<>();
    List<String> preferenceKeys=Arrays.asList(AppPrefs.KEYS);
    for(String key:new String[]{"wifiDownloads","cleanTemporaryCache"}){
      int index=preferenceKeys.indexOf(key);
      if(!options.isEmpty())cardDivider(storageOptions,0);
      Switch option=new Switch(a);
      option.setText(AppPrefs.LABELS[index]);
      NativeControls.prepare(option);
      option.setTextColor(DesignUi.TEXT);option.setTextSize(15);
      option.setPadding(0,a.dp(10),0,a.dp(10));
      ReferenceUi.readable(option);
      option.setChecked(initial.has(key)?initial.optBoolean(key):AppPrefs.enabled(a,key));
      styleAppleSwitch(option);
      storageOptions.addView(option,new LinearLayout.LayoutParams(-1,-2));
      options.put(key,option);
    }
    preferences.addView(storageOptions,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout storageCard=SettingsWorkspaceStyle.group(a);
    polishSettingsGroup(storageCard);
    SettingsWorkspaceStyle.row(a,storageCard,"下载位置与存储","查看保存目录与可清理旧临时文件","folder",()->storage(a));
    polishRowIcon(storageCard,"folder");
    LinearLayout.LayoutParams storageParams=new LinearLayout.LayoutParams(-1,-2);
    storageParams.topMargin=a.dp(10);
    preferences.addView(storageCard,storageParams);

    java.util.function.Supplier<JSONObject> read=()->{
      JSONObject value=J.obj("name",name.getText().toString().trim(),"group",group.getText().toString().trim(),"notes",notes.getText().toString().trim());
      for(Map.Entry<String,Switch> option:options.entrySet()){
        try{value.put(option.getKey(),option.getValue().isChecked());}catch(JSONException ignored){}
      }
      try{
        String ck=fpState.cookiesText==null?"":fpState.cookiesText.trim();
        value.put("hasCookieDraft",!ck.isEmpty());
        value.put("hasSeedDraft",fpState.seedRotated);
        if(fpLoaded[0]!=null)value.put("fingerprintSpec",fpState.toSpecJson());
      }catch(Exception ignored){}
      return value;
    };
    final JSONObject baseline=read.get();
    exit[0]=()->{
      if(saving[0]){a.status("正在保存环境，请稍候");return;}
      JSONObject value=read.get();boolean dirty=false;java.util.Iterator<String> keys=value.keys();while(keys.hasNext()){String key=keys.next();if("fingerprintSpec".equals(key)||"cookiesText".equals(key)||"hasCookieDraft".equals(key)||"hasSeedDraft".equals(key))continue;if(!java.util.Objects.equals(value.opt(key),baseline.opt(key))){dirty=true;break;}}
      if(!dirty&&fpLoaded[0]!=null){
        try{
          if(!fpState.toSpecJson().toString().equals(fpBaselineSpec[0])||fpState.seedRotated)dirty=true;
        }catch(Exception ignored){}
      }
      String curCookies=fpState.cookiesText==null?"":fpState.cookiesText.trim();
      if(!dirty&&!curCookies.equals(initialCookiesRef[0]))dirty=true;
      if(!dirty){dialog.dismiss();return;}
      ReferenceUi.Modal prompt=new ReferenceUi.Modal(a,"退出前保留修改？").hideClose();
      prompt.body.addView(ReferenceUi.modalWarning(a,"file","当前修改尚未保存","存为草稿只会保存填写内容，不会改变运行中的环境。"),new LinearLayout.LayoutParams(-1,-2));
      LinearLayout discardCard=ReferenceUi.modalActionCard(a);
      ReferenceUi.modalRowAction(discardCard,"trash","放弃本次修改",true,()->{prompt.dismiss();dialog.dismiss();});
      LinearLayout.LayoutParams dpLayout=new LinearLayout.LayoutParams(-1,-2);dpLayout.topMargin=a.dp(10);
      prompt.body.addView(discardCard,dpLayout);
      prompt.buttons("继续编辑",prompt::dismiss,"存草稿并退出",()->{prompt.dismiss();if(saveDraftWithSecrets(a,identity,value,fpState))dialog.dismiss();});
      prompt.show();
    };
    Button netButton=softPrimary(a,"配置网络",()->{
      if(!saveDraftWithSecrets(a,identity,read.get(),fpState))return;
      a.getIntent().removeExtra("returnToEnvironmentList");dialog.dismiss();a.status("编辑内容已保存为草稿");a.hub.select(AppHub.NETWORK);
    });
    Ui.Icon netArrow=new Ui.Icon("chevron-right",appleBlue());
    int arrowSz=a.dp(15);
    netArrow.setBounds(0,0,arrowSz,arrowSz);
    netButton.setCompoundDrawables(null,null,netArrow,null);
    netButton.setCompoundDrawablePadding(a.dp(4));
    LinearLayout.LayoutParams netBtnParams=new LinearLayout.LayoutParams(-1,-2);
    netBtnParams.topMargin=a.dp(14);
    net.addView(netButton,netBtnParams);
    appleFooterNote(network,"点击“配置网络”会先暂存草稿，再跳转。");
    updateTabs(a,tabs,host,tab);
    TextView validation=ReferenceUi.prose(ReferenceUi.workspaceText(a,"",ReferenceUi.ACTION_SIZE,appleRedText(),false));
    validation.setTypeface(ReferenceUi.TYPE_MEDIUM);
    validation.setPadding(a.dp(18),a.dp(9),a.dp(14),a.dp(9));
    validation.setVisibility(android.view.View.GONE);
    validation.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
    name.addTextChangedListener(new TextWatcher(){
      @Override public void beforeTextChanged(CharSequence s,int st,int c,int af){}
      @Override public void onTextChanged(CharSequence s,int st,int b,int c){}
      @Override public void afterTextChanged(Editable s){
        if(name.getBackground() instanceof ReferenceUi.FieldWell)((ReferenceUi.FieldWell)name.getBackground()).setError(false);
        if(validation.getVisibility()==android.view.View.VISIBLE&&!saving[0])validation.setVisibility(android.view.View.GONE);
      }
    });
    LinearLayout dockHost=DesignUi.column(a);
    dockHost.setClipChildren(false);dockHost.setClipToPadding(false);
    dockHost.setBackground(EnvironmentWorkspaceStyle.scrollEdge(a));
    dockHost.setPadding(a.dp(16),a.dp(16),a.dp(16),a.dp(12));
    LinearLayout.LayoutParams valParams=new LinearLayout.LayoutParams(-1,-2);
    valParams.setMargins(0,0,0,a.dp(8));
    dockHost.addView(validation,valParams);
    LinearLayout actions=DesignUi.row(a);
    actions.setGravity(Gravity.CENTER_VERTICAL);
    actions.setPadding(a.dp(6),a.dp(6),a.dp(6),a.dp(6));
    actions.setBackground(new ReferenceSurfaces.CardSurfaceDrawable(a,20f));
    Button cancelBtn=DesignUi.button(a,"取消",false,()->{ReferenceUi.hapticTick(actions);exit[0].run();});
    ReferenceUi.stylePill(cancelBtn,false,false);
    cancelBtn.setMinWidth(0);cancelBtn.setMinimumWidth(0);
    Button draftBtn=softPrimary(a,"存草稿",()->{if(saveDraftWithSecrets(a,identity,read.get(),fpState)){dialog.dismiss();a.status("环境草稿已保存，尚未应用");}});
    draftBtn.setMinWidth(0);draftBtn.setMinimumWidth(0);draftBtn.setMinHeight(a.dp(48));draftBtn.setMinimumHeight(a.dp(48));
    Button saveBtn=solidPrimary(a,"保存环境",()->{
      if(saving[0])return;
      final String cookiesRaw=fpState.cookiesText==null?"":fpState.cookiesText.trim();
      if(!cookiesRaw.isEmpty()&&BrowserCookieCodec.parseImport(cookiesRaw).isEmpty()){
        updateTabs(a,tabs,host,BASIC);
        ReferenceUi.hapticReject(validation);
        validation.setText("预置 Cookies 格式无法识别，请粘贴有效 JSON / Netscape 文本或清空后再保存。");
        validation.setTextColor(appleRedText());
        validation.setBackground(new ReferenceUi.AccentBannerDrawable(a,-1));
        validation.setVisibility(android.view.View.VISIBLE);
        return;
      }
      saving[0]=true;editingEnabled(root,false);validation.setText("正在保存…");validation.setTextColor(appleSecondary());validation.setBackground(new ReferenceUi.CardSurfaceDrawable(a,14f));validation.setVisibility(android.view.View.VISIBLE);
      JSONObject value=read.get();java.util.function.Consumer<Boolean> done=ok->{
        saving[0]=false;if(a.isDestroyed())return;if(ok){ReferenceUi.hapticConfirm(root);dialog.dismiss();return;}
        editingEnabled(root,true);
        if(value.optString("name").isEmpty()){updateTabs(a,tabs,host,BASIC);ReferenceUi.fieldError(name,validation,"先给环境填写一个名称，再保存。");}
        else{ReferenceUi.hapticReject(validation);validation.setText("配置未能保存，请核对填写内容后重试。");}
        validation.setTextColor(appleRedText());validation.setBackground(new ReferenceUi.AccentBannerDrawable(a,-1));validation.setVisibility(android.view.View.VISIBLE);
      };
      if(!applyNative(a,identity,value,name)){done.accept(false);return;}
      final ChromiumFingerprintStore.State loadedRef=fpLoaded[0];
      boolean fpDirty=false;
      JSONObject desiredFp=null;
      if(loadedRef!=null){
        try{
          desiredFp=fpState.toSpecJson();
          fpDirty=!desiredFp.toString().equals(fpBaselineSpec[0])||fpState.seedRotated;
        }catch(Exception invalid){
          saving[0]=false;editingEnabled(root,true);
          updateTabs(a,tabs,host,BROWSER);
          ReferenceUi.hapticReject(validation);
          validation.setText("指纹配置无效，请检查后重试。");
          validation.setTextColor(appleRedText());validation.setBackground(new ReferenceUi.AccentBannerDrawable(a,-1));validation.setVisibility(android.view.View.VISIBLE);
          return;
        }
      }
      if(!fpDirty&&cookiesRaw.isEmpty()){
        clearDraftAfterSave(a,identity);
        done.accept(true);
        return;
      }
      final boolean saveFp=fpDirty;
      final JSONObject fpPayload=desiredFp;
      final String nextSeed=fpState.seedRotated?fpState.seed:null;
      new Thread(()->{
        int stagedCookies=0;
        String err="";
        try{
          Context envCtx=Profiles.context(a,identity.slot);
          if(saveFp&&loadedRef!=null&&fpPayload!=null){
            ChromiumFingerprintStore.saveWithSeed(envCtx,identity,loadedRef.revision,fpPayload,nextSeed);
          }
          if(!cookiesRaw.isEmpty()){
            stagedCookies=EnvironmentFingerprintFormUi.stageCookiesIfPresent(envCtx,identity,cookiesRaw);
          }
          EnvironmentBundleManager.clearEditorDraftSecrets(envCtx);
          try{ProfileCatalog.get(a).withIdentity(identity,()->{ProfileCatalog.get(a).draft(identity.slot,null);return null;});}catch(Exception ignored){}
        }catch(Exception ex){
          err=ex.getMessage()==null?"指纹或 Cookie 保存失败，请重试":ex.getMessage();
        }
        final int finalCookies=stagedCookies;
        final String failMsg=err;
        a.handler.post(()->{
          if(a.isDestroyed())return;
          if(!failMsg.isEmpty()){
            saving[0]=false;editingEnabled(root,true);
            ReferenceUi.hapticReject(validation);
            validation.setText(failMsg);
            validation.setTextColor(appleRedText());validation.setBackground(new ReferenceUi.AccentBannerDrawable(a,-1));validation.setVisibility(android.view.View.VISIBLE);
            return;
          }
          if(a.hub!=null)a.hub.refresh();
          if(saveFp&&finalCookies>0)a.status("环境与指纹配置已保存，已预置 "+finalCookies+" 条 Cookie");
          else if(saveFp)a.status("环境与指纹配置已保存（返回网页自动生效）");
          else if(finalCookies>0)a.status("环境配置已保存，已预置 "+finalCookies+" 条 Cookie");
          done.accept(true);
        });
      },"env-editor-fp-save").start();
    });
    saveBtn.setMinWidth(0);saveBtn.setMinimumWidth(0);saveBtn.setMinHeight(a.dp(48));saveBtn.setMinimumHeight(a.dp(48));
    LinearLayout.LayoutParams p0=new LinearLayout.LayoutParams(0,a.dp(48),0.88f);
    LinearLayout.LayoutParams p1=new LinearLayout.LayoutParams(0,a.dp(48),0.96f);p1.setMarginStart(a.dp(6));
    LinearLayout.LayoutParams p2=new LinearLayout.LayoutParams(0,a.dp(48),1.42f);p2.setMarginStart(a.dp(6));
    actions.addView(cancelBtn,p0);actions.addView(draftBtn,p1);actions.addView(saveBtn,p2);
    dockHost.addView(actions,new LinearLayout.LayoutParams(-1,-2));
    FrameLayout stage=(FrameLayout)root.getChildAt(root.getChildCount()-1);
    FrameLayout.LayoutParams dockParams=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM);
    stage.addView(dockHost,dockParams);
    dialog.setOnDismissListener(d->{dialogClosed[0]=true;returnToList(a);});
    dialog.setCanceledOnTouchOutside(false);
    dialog.setContentView(root);
    Window window=dialog.getWindow();
    window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
    root.requestFocus();
    dialog.show();
    if(window!=null){
      window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
      window.setDimAmount(0f);
      if(Build.VERSION.SDK_INT>=30){
        window.setDecorFitsSystemWindows(false);
        root.setOnApplyWindowInsetsListener((v,ins)->{
          android.graphics.Insets safe=ins.getInsets(
              android.view.WindowInsets.Type.systemBars()
                  |android.view.WindowInsets.Type.displayCutout()
                  |android.view.WindowInsets.Type.ime());
          v.setPadding(safe.left,safe.top,safe.right,safe.bottom);
          return ins;
        });
        root.requestApplyInsets();
      }else{
        root.setFitsSystemWindows(true);
      }
      window.setLayout(-1,-1);
      AppAppearance.window(window);
      window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(ReferenceUi.canvasBg()));
      window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
      window.setStatusBarColor(android.graphics.Color.TRANSPARENT);
      window.setNavigationBarColor(android.graphics.Color.TRANSPARENT);
    }
    AppAppearance.shown(dialog);
    for(Switch option:options.values())styleAppleSwitch(option);
  }
  static void updateTabs(MainActivity a,LinearLayout tabs,FrameLayoutHost host,int selected){
    int current=Math.max(0,Math.min(SECTIONS.length-1,selected));
    host.page(current);
    NativeControls.form(host);
    tabs.removeAllViews();
    LinearLayout track=ReferenceUi.tabs(a,SECTIONS,current,index->updateTabs(a,tabs,host,index));
    LinearLayout.LayoutParams trackLayout=new LinearLayout.LayoutParams(-1,-2);
    trackLayout.topMargin=a.dp(2);
    trackLayout.bottomMargin=a.dp(12);
    tabs.addView(track,trackLayout);
  }
  static boolean saveDraftWithSecrets(MainActivity a,EnvironmentSpec.Identity identity,JSONObject value,
                                      EnvironmentFingerprintFormUi.State fpState){
    if(a.isDestroyed()||a.isFinishing()||identity==null)return false;
    try{
      Context envCtx=Profiles.context(a,identity.slot);
      String cookies=fpState!=null&&fpState.cookiesText!=null?fpState.cookiesText.trim():"";
      String rotatedSeed=(fpState!=null&&fpState.seedRotated)?fpState.seed:"";
      EnvironmentBundleManager.saveEditorDraftSecrets(envCtx,cookies,rotatedSeed);
    }catch(Exception secretFail){
      ReferenceUi.message(a,"环境草稿","加密草稿存储失败，请重试，未保存明文 Cookie。");
      return false;
    }
    return saveDraft(a,identity,value);
  }
  static void clearDraftAfterSave(MainActivity a,EnvironmentSpec.Identity identity){
    if(identity==null)return;
    final Context appCtx=a.getApplicationContext();
    new Thread(()->{
      EnvironmentBundleManager.clearEditorDraftSecrets(Profiles.context(appCtx,identity.slot));
      try{ProfileCatalog.get(appCtx).withIdentity(identity,()->{ProfileCatalog.get(appCtx).draft(identity.slot,null);return null;});}catch(Exception ignored){}
    },"env-editor-draft-clear").start();
  }
  static boolean saveDraft(MainActivity a,EnvironmentSpec.Identity identity,JSONObject value){
    if(a.isDestroyed()||a.isFinishing())return false;
    ProfileCatalog catalog=ProfileCatalog.get(a);
    try{
      catalog.withIdentity(identity,()->{
        // Preserve values from older drafts while updating fields this editor supports.
        // Never persist plaintext cookiesText into SQLite.
        JSONObject draft=J.parse(catalog.item(identity.slot).optString("draft"));
        draft.remove("cookiesText");
        for(Iterator<String> keys=value.keys();keys.hasNext();){
          String key=keys.next();
          if("cookiesText".equals(key))continue;
          draft.put(key,value.get(key));
        }
        catalog.draft(identity.slot,draft);return null;
      });
      return true;
    }catch(Exception changed){ReferenceUi.message(a,"环境草稿","环境已变化或草稿暂时无法保存，请重新打开环境后重试。");return false;}
  }
  static boolean validMetadata(MainActivity a,JSONObject value,EditText name){
    String title=value.optString("name").trim();
    if(title.isEmpty()||title.length()>24){a.status("请输入 1–24 字名称");return false;}
    if(value.optString("group").length()>12||value.optString("notes").length()>120){a.status("分组最多 12 字，备注最多 120 字");return false;}
    return true;
  }
  static EnvironmentSpec.Identity editorIdentity(MainActivity a){
    if(a.isDestroyed()||a.isFinishing())return null;
    try{return ProfileCatalog.get(a).identity(Profiles.slot(a));}
    catch(Exception unavailable){return null;}
  }
  static boolean editorCurrent(MainActivity a,EnvironmentSpec.Identity expected){
    return expected!=null&&expected.equals(editorIdentity(a));
  }
  static void unavailable(MainActivity a){a.status("环境已变化或暂不可用。请重新打开环境编辑。");}
  // Preference memory can change before disk confirmation, and SQLite commits separately.
  static void saveFailed(MainActivity a){a.status("配置未能确认保存。填写内容仍保留，请重试。");}

  static boolean applyNative(MainActivity a,EnvironmentSpec.Identity identity,JSONObject value,EditText name){
    if(!editorCurrent(a,identity)){unavailable(a);return false;}
    if(!validMetadata(a,value,name))return false;
    ProfileCatalog catalog=ProfileCatalog.get(a);
    try{
      catalog.withIdentity(identity,()->{
        catalog.details(identity.slot,value.optString("group"),value.optString("notes"));
        if(!AppPrefs.apply(Profiles.context(a,identity.slot),value))throw new IOException("Environment preferences not committed");
        Profiles.rename(a,identity.slot,value.optString("name"));
        return null;
      });
    }catch(Exception changed){saveFailed(a);return false;}
    if(a.hub!=null)a.hub.refresh();
    a.status("环境配置已保存");return true;
  }
  static void editingEnabled(View view,boolean enabled){
    view.setEnabled(enabled);
    if(view instanceof android.view.ViewGroup){
      android.view.ViewGroup group=(android.view.ViewGroup)view;
      for(int i=0;i<group.getChildCount();i++)editingEnabled(group.getChildAt(i),enabled);
    }
  }

  static void storage(MainActivity a){
    ProfileCatalog catalog=ProfileCatalog.get(a);
    EnvironmentSpec.Identity identity=editorIdentity(a);
    if(identity==null)return;
    JSONObject scan=AppPrefs.temporaryCache(a,System.currentTimeMillis(),false);
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(a,"数据与存储").subtitle(Profiles.display(a,Profiles.slot(a))).asSheet();
    LinearLayout summary=ReferenceUi.modalGroup(a);
    LinearLayout strip=ReferenceUi.specStrip(a,new String[][]{
        {"旧临时文件",DownloadTasks.amount(scan.optLong("bytes"))},
        {"任务受保护",scan.optInt("protected")+" 个"},
        {"清理阈值","> 30 天"}
    });
    LinearLayout.LayoutParams stp=new LinearLayout.LayoutParams(-1,-2);stp.setMargins(a.dp(12),a.dp(12),a.dp(12),a.dp(2));
    summary.addView(strip,stp);
    ReferenceUi.modalFieldRow(summary,"下载位置",DefaultDownloads.description(a),true);
    ReferenceUi.modalFieldRow(summary,"可清理旧临时文件",scan.optInt("count")+" 个 / "+DownloadTasks.amount(scan.optLong("bytes")),false);
    ReferenceUi.modalFieldRow(summary,"任务引用中间文件",scan.optInt("protected")+" 个",false);
    dialog.body.addView(summary,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalFooterNote(dialog.body,"清理超过 30 天且未被任务引用的下载中间文件。");
    dialog.buttons("关闭",dialog::dismiss,"清理旧临时文件",()->{
      ReferenceUi.hapticConfirm(dialog.root);
      dialog.dismiss();
      if(!editorCurrent(a,identity))return;
      try{
        JSONObject result=catalog.withIdentity(identity,()->AppPrefs.temporaryCache(a,System.currentTimeMillis(),true));
        a.status("已清理 "+result.optInt("removed")+" 个旧临时文件");
      }catch(Exception changed){ReferenceUi.message(a,"数据与存储","环境已变化或暂时无法清理，请重新打开后重试。");}
    });
    dialog.show();
  }
  static final class FrameLayoutHost extends android.widget.FrameLayout {
    final LinearLayout[] pages;int current=-1;
    FrameLayoutHost(MainActivity a,LinearLayout... views){super(a);pages=views;for(LinearLayout v:views)addView(v);}
    void page(int n){
      int prev=current;current=n;
      for(int i=0;i<pages.length;i++){
        LinearLayout p=pages[i];
        p.animate().cancel();
        if(i==n){
          p.setVisibility(android.view.View.VISIBLE);
          if(prev>=0&&prev!=n&&ReferenceUi.animationsEnabled()){
            float dx=ReferenceUi.dpF(getContext(),n>prev?12f:-12f);
            p.setAlpha(0f);p.setTranslationX(dx);
            p.animate().alpha(1f).translationX(0f).setDuration(210).setInterpolator(ReferenceUi.SPRING_OUT).start();
          }else{
            p.setAlpha(1f);p.setTranslationX(0f);
          }
        }else{
          p.setVisibility(android.view.View.GONE);
          p.setAlpha(1f);p.setTranslationX(0f);
        }
      }
    }
  }
}
