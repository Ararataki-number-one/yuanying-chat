package local.pocketchat;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Build;
import android.text.Layout;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;

/** Horology modal/workspace control builders, telemetry strips, segmented tabs, and glass navigation bars. */
final class ReferenceControls {
  private static final String MENU_GROUP_TAG="pocketchat.modal.menuGroup",MENU_DANGER_TAG="pocketchat.modal.menuDanger";
  private static final int FIELD_ERR_WATCH_TAG=0x50434645;
  private static final int MODAL_CHOICE_NAME_TAG=0x50434d4e;
  private static final int MODAL_CHOICE_CHECK_TAG=0x50434d43;
  static final int HOROLOGY_PROGRESS_TAG=0x50435042;
  private static final int[] WORKSPACE_PAGES={AppHub.CHAT,AppHub.ENVIRONMENTS,AppHub.DOWNLOADS,AppHub.NETWORK,AppHub.SETTINGS};
  private static final String[] WORKSPACE_LABELS={"浏览器","环境","下载","网络","设置"},WORKSPACE_GLYPHS={"browser","window","download","globe","settings"};

  private ReferenceControls() {}

  private static int dp(Context c,int n){return ReferenceUi.dp(c,n);}
  private static float dpF(Context c,float n){return ReferenceUi.dpF(c,n);}

  /** Scroll-linked subpage header: content row determines header height; frost fills only that area. */
  static FrameLayout horologyHeader(Activity a,String title,String subtitle,Runnable back,ScrollView scroll){
    LinearLayout row=DesignUi.row(a);
    FrameLayout header=new FrameLayout(a){
      @Override protected void onMeasure(int widthSpec,int heightSpec){
        measureChildWithMargins(row,widthSpec,0,heightSpec,0);
        int height=resolveSize(row.getMeasuredHeight(),heightSpec);
        super.onMeasure(widthSpec,View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
      }
    };
    header.setClipChildren(false);header.setClipToPadding(false);
    View frost=new View(a);frost.setBackground(new ReferenceSurfaces.AdaptiveSurface(a,0,0xccf7f8fa,0xc413151c));frost.setAlpha(0f);
    frost.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    header.addView(frost,new FrameLayout.LayoutParams(-1,-1));
    View seam=new View(a);seam.setBackground(new ReferenceSurfaces.AdaptiveSurface(a,0,0x14111827,0x1affffff));seam.setAlpha(0f);
    seam.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    header.addView(seam,new FrameLayout.LayoutParams(-1,Math.max(1,Math.round(dpF(a,0.5f))),Gravity.BOTTOM));
    row.setClipChildren(false);row.setClipToPadding(false);
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setPadding(dp(a,14),dp(a,8),dp(a,16),dp(a,10));
    if(back!=null){
      Button backBtn=ReferenceUi.iconButton(a,"back","返回",()->{ReferenceUi.hapticClick(row);back.run();});
      backBtn.setPadding(0,0,0,0);backBtn.setElevation(0f);
      ReferenceSurfaces.AdaptiveSurface backFace=new ReferenceSurfaces.AdaptiveSurface(a,22,0xfffbfcfe,0xff1c1f27,0x21111827,0x22ffffff,Math.max(1,Math.round(dpF(a,0.75f))));
      backBtn.setBackground(new RippleDrawable(
          ColorStateList.valueOf(ReferenceUi.tone(0x14111827,0x24ffffff)),
          backFace,new ReferenceSurfaces.AdaptiveSurface(a,22,Color.WHITE,Color.WHITE)));
      ReferenceUi.attachPressScale(backBtn,0.90f);
      LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(dp(a,44),dp(a,44));bp.setMarginEnd(dp(a,10));
      row.addView(backBtn,bp);
    }
    LinearLayout titles=DesignUi.column(a);titles.setClipChildren(false);
    TextView h=ReferenceUi.displayTitle(a,title,true);ReferenceUi.single(h);
    titles.addView(h,new LinearLayout.LayoutParams(-1,-2));
    TextView sub=null;
    if(subtitle!=null&&!subtitle.isEmpty()){
      sub=ReferenceUi.subTitle(a,subtitle,true);
      LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,-2);sp.topMargin=dp(a,2);
      titles.addView(sub,sp);
    }
    row.addView(titles,new LinearLayout.LayoutParams(0,-2,1));
    header.addView(row,new FrameLayout.LayoutParams(-1,-2));
    if(scroll!=null)bindScrollHeader(scroll,frost,seam,h,sub);
    return header;
  }

  static void bindScrollHeader(ScrollView scroll,View frost,View seam,TextView title,TextView subtitle){
    if(scroll==null)return;
    Context c=scroll.getContext();
    float frostDist=dpF(c,18f),subFadeDist=dpF(c,34f),scaleDist=dpF(c,56f),subShift=dpF(c,4f),titleCenterShift=dpF(c,7f);
    scroll.setOnScrollChangeListener((v,sx,sy,osx,osy)->{
      float f=Math.max(0f,Math.min(1f,sy/frostDist));
      if(frost!=null)frost.setAlpha(f);
      if(seam!=null)seam.setAlpha(f);
      float t=Math.max(0f,Math.min(1f,sy/scaleDist));
      float smooth=t*t*(3f-2f*t);
      if(title!=null){
        title.setPivotX(0f);title.setPivotY(title.getHeight()*0.5f);
        float s=1f-0.11f*smooth;title.setScaleX(s);title.setScaleY(s);
        if(subtitle!=null)title.setTranslationY(titleCenterShift*smooth);
      }
      if(subtitle!=null){
        float sf=Math.max(0f,Math.min(1f,sy/subFadeDist));
        subtitle.setAlpha(1f-sf);
        subtitle.setTranslationY(-subShift*sf);
      }
    });
  }

  static String inferMenuGlyph(String label,boolean destructive){
    if(destructive)return label.contains("关闭")?"close":label.contains("重置")?"refresh":"trash";
    if(label.contains("分享"))return "share";
    if(label.contains("复制"))return "clipboard";
    if(label.contains("另存")||label.contains("保存位置")||label.contains("下载"))return "download";
    if(label.contains("新标签"))return "plus";
    if(label.contains("内核")||label.contains("浏览器")||label.contains("继续浏览")||label.contains("当前标签"))return "browser";
    if(label.contains("会话")||label.contains("离线"))return "chat";
    if(label.equals("打开")||label.contains("草稿")||label.contains("文档"))return "file";
    if(label.contains("编辑")||label.contains("分组与备注"))return "new";
    if(label.contains("网络")||label.contains("IP")||label.contains("线路")||label.contains("测速")||label.contains("入口"))return "globe";
    if(label.contains("环境")||label.contains("窗口"))return "window";
    if(label.contains("刷新")||label.contains("重新连接"))return "refresh";
    if(label.contains("搜索")||label.contains("检索"))return "search";
    if(label.contains("指纹")||label.contains("权限")||label.contains("隐私")||label.contains("拦截")||label.contains("应用锁")||label.contains("DNS"))return "shield";
    if(label.contains("密码本")||label.contains("2FA"))return "lock";
    if(label.contains("打包迁移")||label.contains(".pcenv"))return "backup";
    if(label.contains("桌面快捷")||label.contains("固定到手机桌面"))return "window";
    if(label.contains("Cookie"))return "file";
    if(label.contains("收藏"))return "star";
    if(label.contains("设置"))return "settings";
    if(label.contains("备份"))return "backup";
    if(label.contains("历史"))return "book";
    return "info";
  }

  static LinearLayout modalGroup(Context c){
    LinearLayout group=DesignUi.column(c);
    group.setElevation(0f);
    group.setBackground(new ReferenceSurfaces.CardSurfaceDrawable(c,20f));
    group.setClipToOutline(true);
    return group;
  }

  static LinearLayout modalActionCard(Context c){
    LinearLayout group=DesignUi.column(c);
    group.setElevation(0f);
    group.setBackground(new ReferenceSurfaces.CardSurfaceDrawable(c,15f));
    group.setClipToOutline(true);
    return group;
  }

  static View modalDivider(Context c,int startDp){
    View line=new View(c);
    line.setBackground(new ReferenceSurfaces.AdaptiveSurface(c,0,0x1d111827,0x18ffffff));
    line.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(dpF(c,0.5f))));
    p.setMarginStart(dp(c,startDp));
    p.setMarginEnd(dp(c,16));
    line.setLayoutParams(p);
    return line;
  }

  static TextView modalSection(LinearLayout parent,String title){
    Context c=parent.getContext();
    TextView h=new TextView(c);h.setText(title);h.setTextSize(TypedValue.COMPLEX_UNIT_SP,12f);
    h.setTypeface(ReferenceUi.TYPE_SEMIBOLD);h.setLetterSpacing(0.045f);h.setTextColor(ReferenceUi.tone(0xff4e535e,0xff949ba8));ReferenceUi.crisp(h);
    h.setPadding(dp(c,16),dp(c,parent.getChildCount()==0?4:18),dp(c,16),dp(c,6));
    if(Build.VERSION.SDK_INT>=28)h.setAccessibilityHeading(true);
    parent.addView(h,new LinearLayout.LayoutParams(-1,-2));
    return h;
  }

  static TextView modalFooterNote(LinearLayout parent,String text){
    Context c=parent.getContext();
    TextView note=ReferenceUi.prose(ReferenceUi.workspaceText(c,text,ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));
    note.setTypeface(ReferenceUi.TYPE_REGULAR);
    note.setPadding(dp(c,16),dp(c,8),dp(c,16),dp(c,4));
    parent.addView(note,new LinearLayout.LayoutParams(-1,-2));
    return note;
  }

  static View monogramTile(Context c,String label,int sizeDp){
    String ch="环";
    if(label!=null){String t=label.trim();if(!t.isEmpty())ch=new String(Character.toChars(t.codePointAt(0)));}
    TextView tile=new TextView(c);tile.setText(ch);tile.setTextSize(sizeDp>=32?14:13);
    tile.setTypeface(ReferenceUi.TYPE_SEMIBOLD);ReferenceUi.crisp(tile);
    tile.setTextColor(ReferenceUi.tone(0xff565b66,0xffd0d4de));tile.setGravity(Gravity.CENTER);
    tile.setBackground(new ReferenceSurfaces.AdaptiveSurface(c,sizeDp>=32?9:8,0xfff8fafc,0xff232732,0x12111827,0x1affffff));
    tile.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(dp(c,sizeDp),dp(c,sizeDp));
    p.setMarginEnd(dp(c,12));tile.setLayoutParams(p);
    return tile;
  }

  static LinearLayout modalChoice(LinearLayout group,String title,String detail,String lead,boolean monogram,boolean selected,Runnable click){
    Context c=group.getContext();
    boolean hasLead=lead!=null&&!lead.isEmpty();
    if(group.getChildCount()>0)group.addView(modalDivider(c,hasLead?58:16));
    LinearLayout row=DesignUi.row(c);row.setGravity(Gravity.CENTER_VERTICAL);
    row.setMinimumHeight(dp(c,detail==null||detail.isEmpty()?52:60));
    row.setPadding(dp(c,16),dp(c,11),dp(c,16),dp(c,11));
    row.setBackground(new RippleDrawable(ColorStateList.valueOf(ReferenceUi.tone(0x140067d8,0x2682b3ff)),new ColorDrawable(Color.TRANSPARENT),new ColorDrawable(Color.WHITE)));
    if(hasLead){
      if(monogram)row.addView(monogramTile(c,lead,30));
      else{
        ImageView icon=new ImageView(c);icon.setImageDrawable(new ReferenceSurfaces.IconTileDrawable(c,lead,30,false,false));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(dp(c,30),dp(c,30));ip.setMarginEnd(dp(c,12));row.addView(icon,ip);
      }
    }
    LinearLayout copy=DesignUi.column(c);
    TextView name=ReferenceUi.workspaceText(c,title,15,ReferenceUi.TEXT,selected);name.setMaxLines(3);copy.addView(name);
    if(detail!=null&&!detail.isEmpty()){
      TextView sub=ReferenceUi.workspaceText(c,detail,ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false);
      sub.setPadding(0,dp(c,3),0,0);sub.setFontFeatureSettings("tnum");copy.addView(sub);
    }
    row.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
    ImageView check=new ImageView(c);check.setImageDrawable(new Ui.Icon("check",ReferenceUi.brandBlue()));
    check.setVisibility(selected?View.VISIBLE:View.INVISIBLE);
    check.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(dp(c,18),dp(c,18));cp.setMarginStart(dp(c,10));
    row.addView(check,cp);
    row.setClickable(true);row.setFocusable(true);row.setSelected(selected);
    row.setTag(MODAL_CHOICE_NAME_TAG,name);
    row.setTag(MODAL_CHOICE_CHECK_TAG,check);
    row.setContentDescription(title+(detail==null||detail.isEmpty()?"":"，"+detail)+(selected?"，已选择":""));
    ReferenceUi.attachPressScale(row,0.988f);
    row.setOnClickListener(v->{
      ReferenceUi.hapticTick(v);
      check.setVisibility(View.VISIBLE);
      ReferenceUi.popCheck(check);
      click.run();
    });
    group.addView(row,new LinearLayout.LayoutParams(-1,-2));
    return row;
  }

  /** Updates a modalChoice row's selected visual state in-place so ripples and spring rebounds never clip. */
  static void setModalChoiceSelected(LinearLayout row,boolean selected,boolean animate){
    if(row==null)return;
    boolean was=row.isSelected();
    row.setSelected(selected);
    Object nTag=row.getTag(MODAL_CHOICE_NAME_TAG);
    if(nTag instanceof TextView){
      ((TextView)nTag).setTypeface(selected?ReferenceUi.TYPE_SEMIBOLD:ReferenceUi.TYPE_REGULAR);
    }
    Object cTag=row.getTag(MODAL_CHOICE_CHECK_TAG);
    if(cTag instanceof ImageView){
      ImageView check=(ImageView)cTag;
      check.setVisibility(selected?View.VISIBLE:View.INVISIBLE);
      if(selected&&animate&&!was)ReferenceUi.popCheck(check);
    }
    CharSequence desc=row.getContentDescription();
    if(desc!=null){
      String s=desc.toString().replace("，已选择","");
      row.setContentDescription(selected?s+"，已选择":s);
    }
  }

  static LinearLayout modalFieldRow(LinearLayout group,String key,String value,boolean selectable){
    Context c=group.getContext();
    Object prevTag=group.getChildCount()>0?group.getChildAt(group.getChildCount()-1).getTag():null;
    if(group.getChildCount()>0&&!"horology.topo".equals(prevTag)&&!"horology.spec".equals(prevTag))group.addView(modalDivider(c,16));
    boolean urlStack=value!=null&&(value.startsWith("http://")||value.startsWith("https://"))&&value.length()>24;
    boolean proseStack=value!=null&&value.length()>=28;
    boolean large=urlStack||proseStack||c.getResources().getConfiguration().fontScale>=1.4f;
    LinearLayout row=DesignUi.row(c);row.setOrientation(large?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
    row.setGravity(Gravity.TOP);row.setBaselineAligned(!large);
    row.setPadding(dp(c,16),dp(c,11),dp(c,16),dp(c,11));
    TextView k=ReferenceUi.workspaceText(c,key,ReferenceUi.ACTION_SIZE,ReferenceUi.specKeyInk(),false);k.setTypeface(ReferenceUi.TYPE_REGULAR);
    if(!large)k.setPaddingRelative(0,0,dp(c,12),0);
    row.addView(k,new LinearLayout.LayoutParams(large?-1:dp(c,96),-2));
    TextView v=ReferenceUi.workspaceText(c,value,ReferenceUi.BODY_SIZE,ReferenceUi.inkPrimary(),false);
    boolean hasCjk=false;
    if(value!=null)for(int i=0;i<value.length();i++){if(value.charAt(i)>=0x2E80){hasCjk=true;break;}}
    boolean technical=!hasCjk&&value!=null&&(value.contains(":")||value.startsWith("http://")||value.startsWith("https://")||value.startsWith("SHA"));
    if(technical)ReferenceUi.mono(v);else{v.setTypeface(ReferenceUi.TYPE_MEDIUM);ReferenceUi.tabular(v);}
    v.setTextIsSelectable(selectable);
    if(large)v.setPadding(0,dp(c,4),0,0);
    row.addView(v,new LinearLayout.LayoutParams(large?-1:0,-2,large?0:1));
    group.addView(row,new LinearLayout.LayoutParams(-1,-2));
    return row;
  }

  static EditText modalInput(LinearLayout group,String label,String value,String hint,boolean required){
    Context c=group.getContext();
    boolean first=group.getChildCount()==0;
    LinearLayout block=DesignUi.column(c);
    block.setPadding(dp(c,16),dp(c,first?14:8),dp(c,16),dp(c,12));
    EditText e=new EditText(c);e.setSingleLine(true);NativeControls.prepare(e);
    e.setText(value);e.setHint(hint);e.setTextSize(15);e.setTextColor(ReferenceUi.inkPrimary());e.setHintTextColor(ReferenceUi.secondaryInk());
    e.setPadding(dp(c,14),dp(c,11),dp(c,14),dp(c,11));e.setMinHeight(dp(c,46));
    e.setBackground(new ReferenceSurfaces.FieldWell(c));e.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_NEXT);
    if(label!=null&&!label.isEmpty()){
      LinearLayout head=DesignUi.row(c);head.setPadding(dp(c,2),0,dp(c,2),dp(c,6));
      TextView heading=new TextView(c);heading.setText(label);heading.setTextSize(TypedValue.COMPLEX_UNIT_SP,13f);
      heading.setTypeface(ReferenceUi.TYPE_SEMIBOLD);heading.setLetterSpacing(0.015f);heading.setTextColor(ReferenceUi.secondaryInk());ReferenceUi.crisp(heading);
      heading.setLabelFor(e.getId());e.setContentDescription(label+(required?"，必填":""));
      head.addView(heading,new LinearLayout.LayoutParams(-2,-2));
      if(required){
        TextView req=new TextView(c);req.setText("必填");req.setTextSize(TypedValue.COMPLEX_UNIT_SP,11f);
        req.setTypeface(ReferenceUi.TYPE_SEMIBOLD);req.setLetterSpacing(0.025f);req.setTextColor(ReferenceUi.brandBlue());ReferenceUi.crisp(req);
        req.setPadding(dp(c,6),dp(c,2),dp(c,6),dp(c,2));
        req.setBackground(new ReferenceSurfaces.AdaptiveSurface(c,5,0x140067d8,0x246da4ff));
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-2,-2);rp.setMarginStart(dp(c,6));
        head.addView(req,rp);
      }
      block.addView(head,new LinearLayout.LayoutParams(-1,-2));
    }
    block.addView(e,new LinearLayout.LayoutParams(-1,-2));
    group.addView(block,new LinearLayout.LayoutParams(-1,-2));
    return e;
  }

  // These programmatic rows use the platform theme and custom stateful track/thumb
  // drawables. AppCompat's inflater and Material themes aren't installed here.
  @android.annotation.SuppressLint("UseSwitchCompatOrMaterialCode")
  static CompoundButton newSwitch(Context c){return new Switch(c);}

  static void styleSwitch(CompoundButton control){
    styleSwitch(control,null,null);
  }

  @android.annotation.SuppressLint("UseSwitchCompatOrMaterialCode") // Only platform switches expose these drawables.
  static void styleSwitch(CompoundButton control,ColorStateList thumb,ColorStateList background){
    if(!(control instanceof Switch s))return;
    if(thumb!=null){
      s.setThumbTintList(thumb);
      s.setTrackTintList(background);
      return;
    }
    Context c=s.getContext();
    ReferenceSurfaces.SwitchTrackDrawable track=new ReferenceSurfaces.SwitchTrackDrawable(c,s.isChecked());
    s.setShowText(false);
    s.setSwitchMinWidth(dp(c,46));
    s.setTrackTintList(null);
    s.setThumbTintList(null);
    s.setTrackDrawable(track);
    s.setThumbDrawable(new ReferenceSurfaces.SwitchThumbDrawable(c));
    track.setState(s.getDrawableState());
    s.refreshDrawableState();
    s.jumpDrawablesToCurrentState();
  }

  /** Pill-capped machined horizontal progress track (zero sharp Material corners). */
  static void styleProgressBar(ProgressBar bar,int fillColor){
    if(bar==null)return;
    Context c=bar.getContext();
    ReferenceSurfaces.AdaptiveSurface track=new ReferenceSurfaces.AdaptiveSurface(c,999,0x17111827,0x1fffffff);
    GradientDrawable fill=new GradientDrawable();
    fill.setCornerRadius(dp(c,999));
    fill.setColor(fillColor);
    ClipDrawable progress=new ClipDrawable(fill,Gravity.START,ClipDrawable.HORIZONTAL);
    LayerDrawable layers=new LayerDrawable(new Drawable[]{track,progress});
    layers.setId(0,android.R.id.background);
    layers.setId(1,android.R.id.progress);
    bar.setTag(HOROLOGY_PROGRESS_TAG);
    bar.setProgressTintList(null);
    bar.setProgressBackgroundTintList(null);
    bar.setProgressDrawable(layers);
  }

  static final class SelectorRow {
    final LinearLayout row;
    final TextView valueView;
    private final String label;
    SelectorRow(LinearLayout row,TextView valueView,String label){
      this.row=row;this.valueView=valueView;this.label=label;
    }
    void setValue(String value){setValue(value,false);}
    void setValue(String value,boolean accent){
      String safe=value==null?"":value;
      valueView.setText(safe);
      valueView.setTextColor(accent?ReferenceUi.brandBlue():ReferenceUi.secondaryInk());
      valueView.setTypeface(accent?ReferenceUi.TYPE_MEDIUM:ReferenceUi.TYPE_REGULAR);
      row.setContentDescription(label+"，当前："+safe+"，点击更改");
    }
  }

  /** Horology selector row: left icon tile + label + subtitle current value (muted default / cobalt override) + chevron. */
  static SelectorRow modalSelectorRow(LinearLayout group,String glyph,String label,String value,boolean accentValue,Runnable click){
    Context c=group.getContext();
    boolean hasGlyph=glyph!=null&&!glyph.isEmpty();
    if(group.getChildCount()>0)group.addView(modalDivider(c,hasGlyph?54:16));
    LinearLayout row=DesignUi.row(c);row.setGravity(Gravity.CENTER_VERTICAL);
    row.setMinimumHeight(dp(c,54));
    row.setPadding(dp(c,16),dp(c,11),dp(c,14),dp(c,11));
    row.setBackground(new RippleDrawable(ColorStateList.valueOf(ReferenceUi.tone(0x10111827,0x1cffffff)),new ColorDrawable(Color.TRANSPARENT),new ColorDrawable(Color.WHITE)));
    if(hasGlyph){
      ImageView icon=new ImageView(c);
      icon.setImageDrawable(new ReferenceSurfaces.IconTileDrawable(c,glyph,26,false,false));
      icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(dp(c,26),dp(c,26));ip.setMarginEnd(dp(c,12));
      row.addView(icon,ip);
    }
    LinearLayout copy=DesignUi.column(c);
    TextView title=ReferenceUi.crisp(ReferenceUi.workspaceText(c,label,14,ReferenceUi.inkPrimary(),true));
    title.setTypeface(ReferenceUi.TYPE_MEDIUM);
    copy.addView(title,new LinearLayout.LayoutParams(-1,-2));
    String safeVal=value==null?"":value;
    TextView val=ReferenceUi.crisp(ReferenceUi.workspaceText(c,safeVal,12,accentValue?ReferenceUi.brandBlue():ReferenceUi.secondaryInk(),accentValue));
    val.setTypeface(accentValue?ReferenceUi.TYPE_MEDIUM:ReferenceUi.TYPE_REGULAR);
    val.setMaxLines(2);val.setEllipsize(android.text.TextUtils.TruncateAt.END);
    val.setPadding(0,dp(c,3),0,0);
    copy.addView(val,new LinearLayout.LayoutParams(-1,-2));
    row.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
    ImageView chev=new ImageView(c);
    chev.setImageDrawable(new Ui.Icon("chevron-right",ReferenceUi.chevronInk()));
    chev.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(dp(c,14),dp(c,14));cp.setMarginStart(dp(c,8));
    row.addView(chev,cp);
    row.setClickable(true);row.setFocusable(true);
    row.setContentDescription(label+"，当前："+safeVal+"，点击更改");
    ReferenceUi.attachPressScale(row,0.988f);
    row.setOnClickListener(v->{ReferenceUi.hapticTick(v);click.run();});
    group.addView(row,new LinearLayout.LayoutParams(-1,-2));
    return new SelectorRow(row,val,label);
  }

  /** Luminous Glass quick-action tile for 4-column command grids with semantic jewel-tinted icons. */
  static LinearLayout quickActionTile(Context c,String glyph,String label,boolean active,Runnable click){
    LinearLayout tile=DesignUi.column(c);
    tile.setGravity(Gravity.CENTER);
    tile.setMinimumHeight(dp(c,76));
    tile.setPadding(dp(c,4),dp(c,11),dp(c,4),dp(c,10));
    Drawable face=active
        ?new ReferenceSurfaces.AdaptiveSurface(c,16,0xffedf4ff,0xff15243a,0x440067d8,0x666da4ff,Math.max(1,Math.round(dpF(c,1.0f))))
        :new ReferenceSurfaces.CardSurfaceDrawable(c,16f);
    tile.setBackground(new RippleDrawable(
        ColorStateList.valueOf(ReferenceUi.tone(0x140067d8,0x246da4ff)),face,
        new ReferenceSurfaces.AdaptiveSurface(c,16,Color.WHITE,Color.WHITE)));
    ImageView icon=new ImageView(c);
    icon.setImageDrawable(new ReferenceSurfaces.IconTileDrawable(c,glyph,34,false,active));
    icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    tile.addView(icon,new LinearLayout.LayoutParams(dp(c,34),dp(c,34)));
    TextView lbl=ReferenceUi.crisp(ReferenceUi.workspaceText(c,label,11,active?ReferenceUi.brandBlue():ReferenceUi.inkPrimary(),active));
    lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP,11.5f);
    lbl.setTypeface(active?ReferenceUi.TYPE_SEMIBOLD:ReferenceUi.TYPE_MEDIUM);
    lbl.setGravity(Gravity.CENTER);
    lbl.setMaxLines(1);lbl.setEllipsize(android.text.TextUtils.TruncateAt.END);
    lbl.setPadding(0,dp(c,7),0,0);
    tile.addView(lbl,new LinearLayout.LayoutParams(-1,-2));
    tile.setClickable(true);tile.setFocusable(true);tile.setSelected(active);
    tile.setContentDescription(label+(active?"，已开启":""));
    ReferenceUi.attachPressScale(tile,0.945f);
    tile.setOnClickListener(v->{ReferenceUi.hapticTick(v);click.run();});
    return tile;
  }

  static CompoundButton modalSwitchRow(LinearLayout group,String label,boolean checked){return modalSwitchRow(group,null,label,checked);}

  static CompoundButton modalSwitchRow(LinearLayout group,String glyph,String label,boolean checked){
    Context c=group.getContext();
    boolean hasGlyph=glyph!=null&&!glyph.isEmpty();
    if(group.getChildCount()>0)group.addView(modalDivider(c,hasGlyph?54:16));
    CompoundButton s=newSwitch(c);s.setText(label);s.setTextSize(14f);s.setTypeface(ReferenceUi.TYPE_MEDIUM);s.setTextColor(ReferenceUi.inkPrimary());
    s.setChecked(checked);NativeControls.prepare(s);styleSwitch(s);
    s.setOnCheckedChangeListener((btn,on)->ReferenceUi.hapticTick(btn));
    if(!hasGlyph){
      s.setPadding(dp(c,16),dp(c,12),dp(c,16),dp(c,12));s.setMinHeight(dp(c,52));
      group.addView(s,new LinearLayout.LayoutParams(-1,-2));
      return s;
    }
    LinearLayout row=DesignUi.row(c);row.setGravity(Gravity.CENTER_VERTICAL);
    row.setMinimumHeight(dp(c,52));
    row.setPadding(dp(c,16),dp(c,10),dp(c,16),dp(c,10));
    ImageView icon=new ImageView(c);
    icon.setImageDrawable(new ReferenceSurfaces.IconTileDrawable(c,glyph,26,false,false));
    icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(dp(c,26),dp(c,26));ip.setMarginEnd(dp(c,12));
    row.addView(icon,ip);
    s.setPadding(0,dp(c,2),0,dp(c,2));
    row.addView(s,new LinearLayout.LayoutParams(0,-2,1));
    group.addView(row,new LinearLayout.LayoutParams(-1,-2));
    return s;
  }

  static Button modalRowAction(LinearLayout group,String glyph,String label,boolean destructive,Runnable click){
    Context c=group.getContext();
    if(group.getChildCount()>0)group.addView(modalDivider(c,54));
    Button b=ReferenceUi.link(c,label,()->{ReferenceUi.hapticTick(group);click.run();});
    b.setTextSize(14.5f);b.setTextColor(destructive?ReferenceUi.redInk():ReferenceUi.inkPrimary());
    b.setTypeface(ReferenceUi.TYPE_MEDIUM);b.setLetterSpacing(0.005f);ReferenceUi.crisp(b);
    b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
    b.setPadding(dp(c,16),dp(c,13),dp(c,14),dp(c,13));
    b.setMinHeight(dp(c,52));b.setMinimumHeight(dp(c,52));
    b.setBackground(new RippleDrawable(ColorStateList.valueOf(ReferenceUi.tone(0x10111827,0x1cffffff)),new ColorDrawable(Color.TRANSPARENT),new ColorDrawable(Color.WHITE)));
    ReferenceUi.attachPressScale(b,0.988f);
    ReferenceSurfaces.IconTileDrawable tile=new ReferenceSurfaces.IconTileDrawable(c,glyph,26,destructive,false);
    Drawable chevron=null;
    boolean immediateAction=label!=null&&(label.startsWith("复制")||label.startsWith("重新同步")||label.startsWith("加入本页")
        ||label.startsWith("收藏")||label.startsWith("取消收藏")||label.startsWith("设为默认")||label.startsWith("当前默认")
        ||label.startsWith("选择此环境")||label.startsWith("取消选择")||label.startsWith("测速")||label.startsWith("重新连接")
        ||label.startsWith("恢复默认")||label.startsWith("一键批量测速"));
    if(!destructive&&!immediateAction){Ui.Icon arrow=new Ui.Icon("chevron-right",ReferenceUi.chevronInk());arrow.setBounds(0,0,dp(c,14),dp(c,14));chevron=arrow;}
    b.setCompoundDrawables(tile,null,chevron,null);b.setCompoundDrawablePadding(dp(c,12));
    group.addView(b,new LinearLayout.LayoutParams(-1,-2));
    return b;
  }

  static LinearLayout modalBanner(Context c,String glyph,String title,String detail,boolean positive){
    return modalBannerTone(c,glyph,title,detail,positive?1:-1);
  }
  static LinearLayout modalWarning(Context c,String glyph,String title,String detail){
    return modalBannerTone(c,glyph,title,detail,0);
  }
  static LinearLayout modalInfo(Context c,String glyph,String title,String detail){
    return modalBannerTone(c,glyph,title,detail,2);
  }

  private static LinearLayout modalBannerTone(Context c,String glyph,String title,String detail,int level){
    LinearLayout banner=DesignUi.row(c);banner.setGravity(Gravity.TOP);
    banner.setBackground(new ReferenceSurfaces.AccentBannerDrawable(c,level));
    banner.setPadding(dp(c,15),dp(c,11),dp(c,13),dp(c,11));
    int ink=level==2?ReferenceUi.brandAccent():level>0?ReferenceUi.greenInk():level==0?ReferenceUi.amberInk():ReferenceUi.redInk();
    ImageView icon=new ImageView(c);icon.setImageDrawable(new Ui.Icon(glyph,ink));
    icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(dp(c,16),dp(c,16));ip.topMargin=dp(c,2);ip.setMarginEnd(dp(c,9));
    banner.addView(icon,ip);
    LinearLayout copy=DesignUi.column(c);
    if(title!=null&&!title.isEmpty()){
      TextView h=new TextView(c);h.setText(title);h.setTextSize(TypedValue.COMPLEX_UNIT_SP,13.5f);
      h.setTypeface(ReferenceUi.TYPE_SEMIBOLD);h.setTextColor(level==2?ReferenceUi.inkPrimary():ink);
      ReferenceUi.crisp(h);ReferenceUi.balancedBreaks(h);
      copy.addView(h,new LinearLayout.LayoutParams(-1,-2));
    }
    if(detail!=null&&!detail.isEmpty()){
      TextView sub=ReferenceUi.prose(ReferenceUi.workspaceText(c,detail,ReferenceUi.SECONDARY_SIZE,title==null||title.isEmpty()?ReferenceUi.inkPrimary():ReferenceUi.secondaryInk(),false));
      sub.setTypeface(ReferenceUi.TYPE_REGULAR);
      if(title!=null&&!title.isEmpty())sub.setPadding(0,dp(c,4),0,0);
      copy.addView(sub,new LinearLayout.LayoutParams(-1,-2));
    }
    banner.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
    return banner;
  }

  static LinearLayout modalEmpty(Context c,String glyph,String title,String detail){
    LinearLayout card=modalGroup(c);card.setGravity(Gravity.CENTER_HORIZONTAL);
    card.setPadding(dp(c,16),dp(c,22),dp(c,16),dp(c,22));
    ImageView icon=new ImageView(c);icon.setImageDrawable(new ReferenceSurfaces.IconTileDrawable(c,glyph,36,false,false));
    icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    card.addView(icon,new LinearLayout.LayoutParams(dp(c,36),dp(c,36)));
    TextView h=ReferenceUi.crisp(ReferenceUi.workspaceText(c,title,15,ReferenceUi.inkPrimary(),true));h.setTypeface(ReferenceUi.TYPE_SEMIBOLD);h.setGravity(Gravity.CENTER);h.setPadding(0,dp(c,12),0,0);
    card.addView(h,new LinearLayout.LayoutParams(-1,-2));
    if(detail!=null&&!detail.isEmpty()){
      TextView sub=ReferenceUi.prose(ReferenceUi.workspaceText(c,detail,ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));
      sub.setGravity(Gravity.CENTER);
      sub.setPadding(0,dp(c,5),0,0);card.addView(sub,new LinearLayout.LayoutParams(-1,-2));
    }
    return card;
  }

  static LinearLayout modalImpactPair(Context c,String warnTitle,String warnDetail,String keepTitle,String keepDetail){
    LinearLayout pair=DesignUi.column(c);
    pair.addView(modalBanner(c,"info",warnTitle,warnDetail,false),new LinearLayout.LayoutParams(-1,-2));
    LinearLayout keep=modalBanner(c,"shield",keepTitle,keepDetail,true);
    LinearLayout.LayoutParams kp=new LinearLayout.LayoutParams(-1,-2);kp.topMargin=dp(c,10);
    pair.addView(keep,kp);
    return pair;
  }

  static LinearLayout modalTopicItem(LinearLayout group,String glyph,String title,String detail){
    Context c=group.getContext();
    int itemIndex=1;
    for(int i=0;i<group.getChildCount();i++)if(group.getChildAt(i) instanceof LinearLayout)itemIndex++;
    if(group.getChildCount()>0)group.addView(modalDivider(c,56));
    LinearLayout row=DesignUi.row(c);row.setGravity(Gravity.TOP);
    row.setPadding(dp(c,16),dp(c,13),dp(c,16),dp(c,13));
    ImageView tile=new ImageView(c);tile.setImageDrawable(new ReferenceSurfaces.IconTileDrawable(c,glyph,28,false,false));
    tile.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(dp(c,28),dp(c,28));tp.topMargin=0;tp.setMarginEnd(dp(c,12));
    row.addView(tile,tp);
    LinearLayout copy=DesignUi.column(c);
    if(title!=null&&!title.isEmpty()){
      LinearLayout head=DesignUi.row(c);head.setGravity(Gravity.CENTER_VERTICAL);
      TextView h=ReferenceUi.crisp(ReferenceUi.workspaceText(c,title,ReferenceUi.ACTION_SIZE,ReferenceUi.inkPrimary(),true));
      h.setTextSize(TypedValue.COMPLEX_UNIT_SP,14.5f);h.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
      head.addView(h,new LinearLayout.LayoutParams(0,-2,1));
      TextView idx=ReferenceUi.mono(ReferenceUi.crisp(ReferenceUi.workspaceText(c,(itemIndex<10?"0":"")+itemIndex,11,ReferenceUi.secondaryInk(),false)));
      idx.setBackground(new ReferenceSurfaces.AdaptiveSurface(c,5,0x10111827,0x18ffffff));
      idx.setPadding(dp(c,5),dp(c,1),dp(c,5),dp(c,1));
      idx.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      LinearLayout.LayoutParams ixp=new LinearLayout.LayoutParams(-2,-2);ixp.setMarginStart(dp(c,8));
      head.addView(idx,ixp);
      copy.addView(head,new LinearLayout.LayoutParams(-1,-2));
    }
    if(detail!=null&&!detail.isEmpty()){
      TextView sub=ReferenceUi.prose(ReferenceUi.workspaceText(c,detail,ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));
      sub.setTextIsSelectable(true);sub.setFontFeatureSettings("tnum");
      if(title!=null&&!title.isEmpty())sub.setPadding(0,dp(c,4),0,0);
      copy.addView(sub,new LinearLayout.LayoutParams(-1,-2));
    }
    row.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
    group.addView(row,new LinearLayout.LayoutParams(-1,-2));
    return row;
  }

  static final int HOROLOGY_PRIMARY_PILL_TAG=0x50435050;

  static void stylePill(Button b,boolean primary,boolean destructive){
    if(b==null)return;Context c=b.getContext();
    b.setAllCaps(false);b.setTextSize(TypedValue.COMPLEX_UNIT_SP,14.5f);
    b.setTypeface(primary?ReferenceUi.TYPE_SEMIBOLD:ReferenceUi.TYPE_MEDIUM);
    b.setLetterSpacing(primary?0.015f:0.005f);ReferenceUi.crisp(b);
    b.setMinHeight(dp(c,48));b.setMinimumHeight(dp(c,48));
    b.setPadding(dp(c,16),dp(c,11),dp(c,16),dp(c,11));b.setStateListAnimator(null);
    if(primary){
      b.setTag(HOROLOGY_PRIMARY_PILL_TAG,destructive?null:Boolean.TRUE);
      b.setTextColor(destructive?Color.WHITE:ReferenceUi.primaryOnSolid());
      ReferenceSurfaces.AdaptiveSurface face=destructive
          ?new ReferenceSurfaces.AdaptiveSurface(c,14,0xffdc2626,0xffd42a36,0x18ffffff,0x18ffffff)
          :new ReferenceSurfaces.AdaptiveSurface(c,14,0xff16171a,0xfff6f7f9,0x16ffffff,0x18000000);
      b.setBackground(new RippleDrawable(ColorStateList.valueOf(destructive?0x33ffffff:ReferenceUi.tone(0x24ffffff,0x1a000000)),face,new ReferenceSurfaces.AdaptiveSurface(c,14,Color.WHITE,Color.WHITE)));
    }else{
      b.setTag(HOROLOGY_PRIMARY_PILL_TAG,null);
      b.setTextColor(destructive?ReferenceUi.redInk():ReferenceUi.inkPrimary());
      ReferenceSurfaces.AdaptiveSurface face=new ReferenceSurfaces.AdaptiveSurface(c,14,0xffeef1f6,0xff242834,0x140f172a,0x22ffffff);
      b.setBackground(new RippleDrawable(ColorStateList.valueOf(ReferenceUi.tone(0x12111827,0x20ffffff)),face,new ReferenceSurfaces.AdaptiveSurface(c,14,Color.WHITE,Color.WHITE)));
    }
    ReferenceUi.attachPressScale(b,0.975f);
    NativeControls.markPrepared(b);
  }

  static void restyleModalControls(View view){
    if(view instanceof Switch)styleSwitch((Switch)view);
    else if(view instanceof ViewGroup){
      ViewGroup group=(ViewGroup)view;
      Object tag=group.getTag();
      if((MENU_DANGER_TAG.equals(tag)||MENU_GROUP_TAG.equals(tag))&&group.getChildCount()==1){
        group.setBackground(new ReferenceSurfaces.CardSurfaceDrawable(group.getContext(),15f));
      }
      for(int i=0;i<group.getChildCount();i++)restyleModalControls(group.getChildAt(i));
    }
  }

  static Button menuAction(ReferenceModal panel,String label,Runnable run){
    Context c=panel.a;
    boolean destructive=ReferenceUi.isDestructiveLabel(label);
    String tag=destructive?MENU_DANGER_TAG:MENU_GROUP_TAG;
    LinearLayout group=null;
    int count=panel.body.getChildCount();
    if(count>0){
      View last=panel.body.getChildAt(count-1);
      if(last instanceof LinearLayout&&tag.equals(last.getTag()))group=(LinearLayout)last;
    }
    if(group==null){
      group=modalGroup(c);group.setTag(tag);
      LinearLayout.LayoutParams gp=new LinearLayout.LayoutParams(-1,-2);
      if(count>0)gp.topMargin=dp(c,destructive?10:8);
      panel.body.addView(group,gp);
    }
    String glyph=inferMenuGlyph(label,destructive);
    return modalRowAction(group,glyph,label,destructive,run);
  }

  /** Inset 3dp vertical red pill-bar error banner replacing legacy Android EditText.setError() popups. */
  static TextView modalErrorBanner(LinearLayout parent){
    Context c=parent.getContext();
    TextView err=ReferenceUi.prose(ReferenceUi.workspaceText(c,"",ReferenceUi.ACTION_SIZE,ReferenceUi.redInk(),false));
    err.setTypeface(ReferenceUi.TYPE_MEDIUM);
    err.setPadding(dp(c,18),dp(c,9),dp(c,14),dp(c,9));
    err.setBackground(new ReferenceSurfaces.AccentBannerDrawable(c,-1));
    err.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    err.setVisibility(View.GONE);
    LinearLayout.LayoutParams ep=new LinearLayout.LayoutParams(-1,-2);
    ep.topMargin=dp(c,10);
    parent.addView(err,ep);
    return err;
  }

  static void fieldError(EditText field,TextView banner,String message){
    if(field!=null){
      if(field.getBackground() instanceof ReferenceSurfaces.FieldWell)((ReferenceSurfaces.FieldWell)field.getBackground()).setError(true);
      field.requestFocus();
      ReferenceUi.hapticReject(field);
      if(!Boolean.TRUE.equals(field.getTag(FIELD_ERR_WATCH_TAG))){
        field.setTag(FIELD_ERR_WATCH_TAG,Boolean.TRUE);
        field.addTextChangedListener(new android.text.TextWatcher(){
          @Override public void beforeTextChanged(CharSequence s,int st,int c,int a){}
          @Override public void onTextChanged(CharSequence s,int st,int b,int c){}
          @Override public void afterTextChanged(android.text.Editable s){
            if(field.getBackground() instanceof ReferenceSurfaces.FieldWell)((ReferenceSurfaces.FieldWell)field.getBackground()).setError(false);
            if(banner!=null&&banner.getVisibility()==View.VISIBLE)banner.setVisibility(View.GONE);
          }
        });
      }
    }
    if(banner!=null){banner.setText(message);banner.setTextColor(ReferenceUi.redInk());banner.setVisibility(View.VISIBLE);}
  }

  /** Swiss 3-segment instrument progress rail: unidirectional hierarchy (pending < done < sole cobalt active). */
  static LinearLayout stepRail(Context c,String[] steps,int current,java.util.function.IntConsumer jump){
    LinearLayout wrap=DesignUi.column(c);
    LinearLayout bars=DesignUi.row(c);
    for(int i=0;i<steps.length;i++){
      View seg=new View(c);
      boolean done=i<current,active=i==current;
      seg.setBackground(active
          ?new ReferenceSurfaces.AdaptiveSurface(c,999,0xff0067d8,0xff6da4ff)
          :done
              ?new ReferenceSurfaces.AdaptiveSurface(c,999,0x55111827,0x52ffffff)
              :new ReferenceSurfaces.AdaptiveSurface(c,999,0x1a111827,0x1cffffff));
      seg.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(0,dp(c,active?4:3),1);
      if(i>0)bp.setMarginStart(dp(c,6));
      bars.addView(seg,bp);
      if(active&&ReferenceUi.animationsEnabled()){
        seg.setPivotX(0f);seg.setScaleX(0.35f);
        seg.animate().scaleX(1f).setDuration(240).setInterpolator(ReferenceUi.SPRING_OUT).start();
      }
    }
    bars.setGravity(Gravity.CENTER_VERTICAL);
    wrap.addView(bars,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout labels=DesignUi.row(c);
    labels.setPadding(0,dp(c,7),0,0);
    for(int i=0;i<steps.length;i++){
      final int idx=i;boolean done=i<current,active=i==current;
      LinearLayout cell=DesignUi.row(c);cell.setGravity(Gravity.CENTER_VERTICAL);
      int numInk=active?ReferenceUi.brandBlue():done?ReferenceUi.tone(0xff374151,0xffc2c7d4):ReferenceUi.tone(0xff5f6673,0xff8d94a3);
      int txtInk=active?ReferenceUi.inkPrimary():done?ReferenceUi.tone(0xff374151,0xffc2c7d4):ReferenceUi.tone(0xff5f6673,0xff8d94a3);
      TextView num=ReferenceUi.mono(ReferenceUi.crisp(ReferenceUi.workspaceText(c,"0"+(i+1),11,numInk,active)));
      num.setPaddingRelative(0,0,dp(c,4),0);
      cell.addView(num,new LinearLayout.LayoutParams(-2,-2));
      TextView txt=ReferenceUi.crisp(ReferenceUi.workspaceText(c,steps[i],12,txtInk,active));
      txt.setTypeface(active?ReferenceUi.TYPE_SEMIBOLD:done?ReferenceUi.TYPE_MEDIUM:ReferenceUi.TYPE_REGULAR);ReferenceUi.single(txt);
      cell.addView(txt,new LinearLayout.LayoutParams(0,-2,1));
      if(done&&jump!=null){
        cell.setClickable(true);cell.setFocusable(true);
        cell.setContentDescription("返回步骤 "+(i+1)+"："+steps[i]);
        cell.setOnClickListener(v->{ReferenceUi.hapticTick(v);jump.accept(idx);});
      }
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
      if(i>0)lp.setMarginStart(dp(c,6));
      labels.addView(cell,lp);
    }
    wrap.addView(labels,new LinearLayout.LayoutParams(-1,-2));
    return wrap;
  }

  /** Recessed 14dp machined 2-node route topology schematic strip (Entry -- Halo LED --> Exit). */
  static LinearLayout routeTopologyStrip(Context c,String entryName,String entryMeta,String exitName,String exitMeta,int statusTone){
    return routeTopologyStrip(c,entryName,entryMeta,"固定出口",exitName,exitMeta,statusTone);
  }
  static LinearLayout routeTopologyStrip(Context c,String entryName,String entryMeta,String exitTag,String exitName,String exitMeta,int statusTone){
    LinearLayout strip=DesignUi.row(c);
    strip.setTag("horology.topo");
    strip.setGravity(Gravity.CENTER_VERTICAL);
    strip.setBackground(new ReferenceSurfaces.RecessedBoxDrawable(c,14f));
    strip.setPadding(dp(c,12),dp(c,10),dp(c,12),dp(c,10));
    LinearLayout left=DesignUi.column(c);
    TextView lTag=ReferenceUi.crisp(ReferenceUi.workspaceText(c,"入口节点",11,ReferenceUi.secondaryInk(),false));lTag.setTypeface(ReferenceUi.TYPE_SEMIBOLD);lTag.setLetterSpacing(0.03f);
    left.addView(lTag);
    TextView lName=ReferenceUi.mono(ReferenceUi.crisp(ReferenceUi.workspaceText(c,entryName,12,ReferenceUi.inkPrimary(),true)));ReferenceUi.single(lName);lName.setPadding(0,dp(c,3),0,0);
    left.addView(lName);
    if(entryMeta!=null&&!entryMeta.isEmpty()){
      TextView lSub=ReferenceUi.tabular(ReferenceUi.crisp(ReferenceUi.workspaceText(c,entryMeta,11,ReferenceUi.secondaryInk(),false)));ReferenceUi.single(lSub);lSub.setPadding(0,dp(c,3),0,dp(c,2));
      left.addView(lSub);
    }
    strip.addView(left,new LinearLayout.LayoutParams(0,-2,1f));
    ReferenceSurfaces.RouteBridgeView bridge=new ReferenceSurfaces.RouteBridgeView(c,statusTone);
    float bridgeWeight=c.getResources().getConfiguration().screenWidthDp<360?0.65f:1.22f;
    LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(0,dp(c,18),bridgeWeight);
    bp.setMarginStart(dp(c,4));bp.setMarginEnd(dp(c,4));
    strip.addView(bridge,bp);
    LinearLayout right=DesignUi.column(c);right.setGravity(Gravity.END);
    String rightLabel=exitTag==null||exitTag.isEmpty()?"固定出口":exitTag;
    TextView rTag=ReferenceUi.crisp(ReferenceUi.workspaceText(c,rightLabel,11,ReferenceUi.secondaryInk(),false));rTag.setTypeface(ReferenceUi.TYPE_SEMIBOLD);rTag.setLetterSpacing(0.03f);rTag.setGravity(Gravity.END);
    right.addView(rTag,new LinearLayout.LayoutParams(-2,-2));
    TextView rName=ReferenceUi.mono(ReferenceUi.crisp(ReferenceUi.workspaceText(c,exitName,12,ReferenceUi.inkPrimary(),true)));ReferenceUi.single(rName);rName.setGravity(Gravity.END);rName.setPadding(0,dp(c,3),0,0);
    right.addView(rName,new LinearLayout.LayoutParams(-2,-2));
    if(exitMeta!=null&&!exitMeta.isEmpty()){
      TextView rSub=ReferenceUi.crisp(ReferenceUi.workspaceText(c,exitMeta,11,ReferenceUi.secondaryInk(),false));
      if(exitMeta.matches("[0-9a-zA-Z.:\\- ]+"))ReferenceUi.mono(rSub);else ReferenceUi.tabular(rSub);
      ReferenceUi.single(rSub);rSub.setGravity(Gravity.END);rSub.setPadding(0,dp(c,3),0,dp(c,2));
      right.addView(rSub,new LinearLayout.LayoutParams(-2,-2));
    }
    strip.addView(right,new LinearLayout.LayoutParams(0,-2,1f));
    return strip;
  }

  /** Machined recessed horizontal telemetry spec strip separated by 0.5dp vertical hairlines. */
  static LinearLayout specStrip(Context c,String[][] pairs){
    LinearLayout strip=DesignUi.row(c);
    strip.setTag("horology.spec");
    strip.setGravity(Gravity.CENTER_VERTICAL);
    strip.setBackground(new ReferenceSurfaces.RecessedBoxDrawable(c,14f));
    strip.setPadding(dp(c,6),dp(c,10),dp(c,6),dp(c,10));
    for(int i=0;i<pairs.length;i++){
      if(i>0){
        View vDiv=new View(c);vDiv.setBackground(new ReferenceSurfaces.AdaptiveSurface(c,0,0x24111827,0x29ffffff));
        vDiv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        strip.addView(vDiv,new LinearLayout.LayoutParams(Math.max(1,Math.round(dpF(c,0.5f))),dp(c,24)));
      }
      LinearLayout cell=DesignUi.column(c);cell.setGravity(Gravity.CENTER_HORIZONTAL);cell.setPadding(dp(c,6),0,dp(c,6),0);
      TextView k=ReferenceUi.crisp(ReferenceUi.workspaceText(c,pairs[i][0],11,ReferenceUi.secondaryInk(),false));k.setTypeface(ReferenceUi.TYPE_SEMIBOLD);k.setLetterSpacing(0.03f);k.setGravity(Gravity.CENTER);
      cell.addView(k,new LinearLayout.LayoutParams(-1,-2));
      TextView v=ReferenceUi.crisp(ReferenceUi.workspaceText(c,pairs[i][1],12,ReferenceUi.inkPrimary(),true));
      v.setTypeface(ReferenceUi.TYPE_SEMIBOLD);ReferenceUi.tabular(v);
      ReferenceUi.single(v);v.setGravity(Gravity.CENTER);v.setPadding(0,dp(c,3),0,0);
      cell.addView(v,new LinearLayout.LayoutParams(-1,-2));
      strip.addView(cell,new LinearLayout.LayoutParams(0,-2,1));
    }
    return strip;
  }

  /** Precision segmented capacity gauge for bounded queues (tabs 3/8, basket 3/10). */
  static LinearLayout capacityBar(Context c,String label,int used,int max){
    int safeMax=Math.max(1,max),clamped=Math.max(0,Math.min(safeMax,used));
    boolean nearFull=clamped>=Math.max(1,safeMax-1);
    LinearLayout plate=DesignUi.column(c);
    plate.setBackground(new ReferenceSurfaces.RecessedBoxDrawable(c,14f));
    plate.setPadding(dp(c,12),dp(c,10),dp(c,12),dp(c,11));
    LinearLayout head=DesignUi.row(c);head.setGravity(Gravity.CENTER_VERTICAL);
    TextView lbl=ReferenceUi.crisp(ReferenceUi.workspaceText(c,label,12,ReferenceUi.secondaryInk(),false));
    lbl.setTypeface(ReferenceUi.TYPE_MEDIUM);ReferenceUi.single(lbl);
    head.addView(lbl,new LinearLayout.LayoutParams(0,-2,1));
    TextView ratio=ReferenceUi.mono(ReferenceUi.crisp(ReferenceUi.workspaceText(c,clamped+" / "+safeMax,12,nearFull?ReferenceUi.amberInk():ReferenceUi.inkPrimary(),true)));
    ratio.setPaddingRelative(dp(c,8),0,0,0);
    head.addView(ratio,new LinearLayout.LayoutParams(-2,-2));
    plate.addView(head,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout rail=DesignUi.row(c);rail.setGravity(Gravity.CENTER_VERTICAL);rail.setPadding(0,dp(c,8),0,0);
    int segLight=nearFull?0xffd97706:0xff0067d8,segDark=nearFull?0xffff9248:0xff6da4ff;
    for(int i=0;i<safeMax;i++){
      View seg=new View(c);
      seg.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      seg.setBackground(i<clamped
          ?new ReferenceSurfaces.AdaptiveSurface(c,999,segLight,segDark)
          :new ReferenceSurfaces.AdaptiveSurface(c,999,0x28111827,0x1cffffff));
      LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(0,dp(c,4),1);
      if(i>0)sp.setMarginStart(dp(c,3));
      rail.addView(seg,sp);
    }
    plate.addView(rail,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.animateCapacitySegments(rail);
    plate.setContentDescription(label+"，已用 "+clamped+" / "+safeMax);
    return plate;
  }

  /** Compact 3-column recessed site permission posture plate with status Halo LEDs. */
  static LinearLayout permissionPostureStrip(Context c,String[][] items){
    LinearLayout strip=DesignUi.row(c);
    strip.setTag("horology.spec");
    strip.setGravity(Gravity.CENTER_VERTICAL);
    strip.setBackground(new ReferenceSurfaces.RecessedBoxDrawable(c,14f));
    strip.setPadding(dp(c,6),dp(c,10),dp(c,6),dp(c,10));
    for(int i=0;i<items.length;i++){
      if(i>0){
        View vDiv=new View(c);vDiv.setBackground(new ReferenceSurfaces.AdaptiveSurface(c,0,0x24111827,0x29ffffff));
        vDiv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        strip.addView(vDiv,new LinearLayout.LayoutParams(Math.max(1,Math.round(dpF(c,0.5f))),dp(c,24)));
      }
      LinearLayout cell=DesignUi.column(c);cell.setGravity(Gravity.CENTER_HORIZONTAL);cell.setPadding(dp(c,4),0,dp(c,4),0);
      TextView k=ReferenceUi.crisp(ReferenceUi.workspaceText(c,items[i][0],11,ReferenceUi.secondaryInk(),false));
      k.setTypeface(ReferenceUi.TYPE_SEMIBOLD);k.setLetterSpacing(0.03f);k.setGravity(Gravity.CENTER);ReferenceUi.single(k);
      cell.addView(k,new LinearLayout.LayoutParams(-1,-2));
      LinearLayout valRow=DesignUi.row(c);valRow.setGravity(Gravity.CENTER);valRow.setPadding(0,dp(c,4),0,0);
      ImageView dot=new ImageView(c);dot.setImageDrawable(new ReferenceSurfaces.HaloDotDrawable(c,ReferenceUi.brandAccent()));
      dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      LinearLayout.LayoutParams dpLed=new LinearLayout.LayoutParams(dp(c,8),dp(c,8));dpLed.setMarginEnd(dp(c,4));
      valRow.addView(dot,dpLed);
      TextView v=ReferenceUi.crisp(ReferenceUi.workspaceText(c,items[i][1],11,ReferenceUi.inkPrimary(),true));
      v.setTypeface(ReferenceUi.TYPE_SEMIBOLD);ReferenceUi.single(v);
      valRow.addView(v,new LinearLayout.LayoutParams(-2,-2));
      cell.addView(valRow,new LinearLayout.LayoutParams(-2,-2));
      strip.addView(cell,new LinearLayout.LayoutParams(0,-2,1));
    }
    return strip;
  }

  /** Compact uppercase protocol or file-extension micro-badge (ASCII mono or CJK tabular). */
  static TextView microTag(Context c,String text,int tone){
    int ink=tone==1?ReferenceUi.greenInk():tone==-1?ReferenceUi.amberInk():tone==2?ReferenceUi.brandBlue():ReferenceUi.secondaryInk();
    int bgL=tone==1?0x1615804e:tone==-1?0x18d97706:tone==2?0x140067d8:0x10111827;
    int bgD=tone==1?0x2634d38b:tone==-1?0x26ff9248:tone==2?0x246da4ff:0x1affffff;
    TextView tag=ReferenceUi.crisp(ReferenceUi.workspaceText(c,text,11,ink,true));
    if(text!=null&&text.matches("[0-9a-zA-Z._\\-/: ]+"))ReferenceUi.mono(tag);else{tag.setTypeface(ReferenceUi.TYPE_SEMIBOLD);ReferenceUi.tabular(tag);}
    tag.setPadding(dp(c,6),dp(c,2),dp(c,6),dp(c,2));
    tag.setBackground(new ReferenceSurfaces.AdaptiveSurface(c,5,bgL,bgD));
    ReferenceUi.single(tag);
    return tag;
  }

  private static int parseDiagMs(String raw,String[] keys){
    if(raw==null||raw.isEmpty())return -1;
    String[] lines=raw.split("\n");
    for(String line:lines){
      String low=line.trim().toLowerCase(java.util.Locale.ROOT);
      for(String key:keys){
        if(low.startsWith(key+":")||low.startsWith(key+" ")||low.startsWith(key+"=")){
          int i=key.length();
          while(i<low.length()&&(low.charAt(i)<'0'||low.charAt(i)>'9'))i++;
          if(i>=low.length())continue;
          int j=i;while(j<low.length()&&low.charAt(j)>='0'&&low.charAt(j)<='9')j++;
          String tail=low.substring(j).trim();
          if(tail.isEmpty()||tail.startsWith("ms")){
            try{return Integer.parseInt(low.substring(i,j));}catch(NumberFormatException ignored){}
          }
        }
      }
    }
    return -1;
  }

  private static CharSequence formatMs(int value){
    String num=Integer.toString(value);
    android.text.SpannableString s=new android.text.SpannableString(num+"\u2009ms");
    int uStart=num.length()+1;
    s.setSpan(new android.text.style.RelativeSizeSpan(0.86f),uStart,s.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    s.setSpan(new android.text.style.ForegroundColorSpan(ReferenceUi.secondaryInk()),uStart,s.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    return s;
  }

  /** Precision Horology latency waterfall built directly from numeric diagnostic telemetry lines. */
  static LinearLayout latencyWaterfall(Context c,String rawDiagnostics){
    if(rawDiagnostics==null||rawDiagnostics.isEmpty())return null;
    int dns=parseDiagMs(rawDiagnostics,new String[]{"dns"});
    int tcp=parseDiagMs(rawDiagnostics,new String[]{"connect","tcp"});
    int tls=parseDiagMs(rawDiagnostics,new String[]{"tls","handshake"});
    int ttfb=parseDiagMs(rawDiagnostics,new String[]{"ttfb","first-byte"});
    int total=parseDiagMs(rawDiagnostics,new String[]{"total","elapsed"});
    java.util.List<String> labels=new java.util.ArrayList<>();
    java.util.List<Integer> values=new java.util.ArrayList<>();
    if(dns>=0){labels.add("DNS");values.add(dns);}
    if(tcp>=0){labels.add("TCP");values.add(tcp);}
    if(tls>=0){labels.add("TLS");values.add(tls);}
    if(ttfb>=0){labels.add("TTFB");values.add(ttfb);}
    if(labels.size()<2)return null;
    int sum=0;for(int v:values)sum+=v;
    int scale=Math.max(1,Math.max(total,sum));
    String low=rawDiagnostics.toLowerCase(java.util.Locale.ROOT);
    boolean verifyOk=low.contains("verify")&&(low.contains("ok")||low.contains("pass")||low.contains("通过"));
    boolean verifyFail=low.contains("verify")&&!verifyOk&&(low.contains("fail")||low.contains("err")||low.contains("失败"));
    LinearLayout plate=DesignUi.column(c);
    plate.setBackground(new ReferenceSurfaces.RecessedBoxDrawable(c,14f));
    plate.setPadding(dp(c,12),dp(c,11),dp(c,12),dp(c,11));
    LinearLayout head=DesignUi.row(c);head.setGravity(Gravity.CENTER_VERTICAL);
    int headTone=verifyOk?ReferenceUi.greenInk():verifyFail?ReferenceUi.redInk():ReferenceUi.brandAccent();
    ImageView dot=new ImageView(c);dot.setImageDrawable(new ReferenceSurfaces.HaloDotDrawable(c,headTone));
    dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams dpLed=new LinearLayout.LayoutParams(dp(c,10),dp(c,10));dpLed.setMarginEnd(dp(c,6));
    head.addView(dot,dpLed);
    TextView hTitle=ReferenceUi.crisp(ReferenceUi.workspaceText(c,verifyOk?"链路核验通过":verifyFail?"链路核验异常":"连接阶段耗时",12,verifyOk?ReferenceUi.greenInk():verifyFail?ReferenceUi.redInk():ReferenceUi.inkPrimary(),true));
    hTitle.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    head.addView(hTitle,new LinearLayout.LayoutParams(0,-2,1));
    TextView hTotal=ReferenceUi.mono(ReferenceUi.crisp(ReferenceUi.workspaceText(c,"",13,ReferenceUi.inkPrimary(),true)));
    hTotal.setText(formatMs(total>0?total:sum));
    head.addView(hTotal,new LinearLayout.LayoutParams(-2,-2));
    plate.addView(head,new LinearLayout.LayoutParams(-1,-2));
    View rule=new View(c);rule.setBackground(new ReferenceSurfaces.AdaptiveSurface(c,0,0x14111827,0x1cffffff));
    rule.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(dpF(c,0.5f))));
    rp.topMargin=dp(c,9);rp.bottomMargin=dp(c,8);
    plate.addView(rule,rp);
    int offset=0;
    for(int i=0;i<labels.size();i++){
      int val=values.get(i);
      LinearLayout row=DesignUi.row(c);row.setGravity(Gravity.CENTER_VERTICAL);
      if(i>0)row.setPadding(0,dp(c,7),0,0);
      TextView k=ReferenceUi.mono(ReferenceUi.crisp(ReferenceUi.workspaceText(c,labels.get(i),11,ReferenceUi.secondaryInk(),false)));
      row.addView(k,new LinearLayout.LayoutParams(dp(c,40),-2));
      int barColor=val>=150?ReferenceUi.amberAccent():ReferenceUi.brandAccent();
      ReferenceSurfaces.WaterfallTrackView bar=new ReferenceSurfaces.WaterfallTrackView(c,offset/(float)scale,val/(float)scale,barColor);
      LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(0,dp(c,6),1);
      bp.setMarginStart(dp(c,4));bp.setMarginEnd(dp(c,8));
      row.addView(bar,bp);
      TextView ms=ReferenceUi.mono(ReferenceUi.crisp(ReferenceUi.workspaceText(c,"",11,ReferenceUi.inkPrimary(),false)));
      ms.setText(formatMs(val));
      ms.setGravity(Gravity.END);
      row.addView(ms,new LinearLayout.LayoutParams(dp(c,46),-2));
      plate.addView(row,new LinearLayout.LayoutParams(-1,-2));
      offset+=val;
    }
    return plate;
  }

  /** Live 4-segment Swiss encryption password strength meter anchored directly to primary password field. */
  static class PasswordMeter {
    final LinearLayout view;
    private final Context c;
    private final View[] bars=new View[4];
    private final ImageView dot;
    private final TextView status,counter;
    PasswordMeter(Context c){
      this.c=c;
      view=DesignUi.column(c);
      view.setPadding(dp(c,16),0,dp(c,16),dp(c,8));
      LinearLayout rail=DesignUi.row(c);rail.setGravity(Gravity.CENTER_VERTICAL);
      for(int i=0;i<4;i++){
        View seg=new View(c);
        seg.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(c,3),1);
        if(i>0)lp.setMarginStart(dp(c,5));
        rail.addView(seg,lp);bars[i]=seg;
      }
      view.addView(rail,new LinearLayout.LayoutParams(-1,-2));
      LinearLayout meta=DesignUi.row(c);meta.setGravity(Gravity.CENTER_VERTICAL);meta.setPadding(0,dp(c,6),0,0);
      dot=new ImageView(c);dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      LinearLayout.LayoutParams dpLed=new LinearLayout.LayoutParams(dp(c,10),dp(c,10));dpLed.setMarginEnd(dp(c,6));
      meta.addView(dot,dpLed);
      status=ReferenceUi.crisp(ReferenceUi.workspaceText(c,"",12,ReferenceUi.secondaryInk(),false));
      status.setTypeface(ReferenceUi.TYPE_MEDIUM);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
      meta.addView(status,new LinearLayout.LayoutParams(0,-2,1));
      counter=ReferenceUi.mono(ReferenceUi.crisp(ReferenceUi.workspaceText(c,"",11,ReferenceUi.secondaryInk(),false)));
      counter.setPaddingRelative(dp(c,8),0,0,0);
      meta.addView(counter,new LinearLayout.LayoutParams(-2,-2));
      view.addView(meta,new LinearLayout.LayoutParams(-1,-2));
      update("");
    }
    void update(CharSequence pwd){
      int len=pwd==null?0:pwd.length();
      boolean hasLow=false,hasUp=false,hasDig=false,hasSym=false;
      for(int i=0;i<len;i++){
        char ch=pwd.charAt(i);
        if(ch>='a'&&ch<='z')hasLow=true;
        else if(ch>='A'&&ch<='Z')hasUp=true;
        else if(ch>='0'&&ch<='9')hasDig=true;
        else hasSym=true;
      }
      int classes=(hasLow?1:0)+(hasUp?1:0)+(hasDig?1:0)+(hasSym?1:0);
      int level=len==0?0:len<10?1:(classes<=1&&len<14)?2:((classes>=3&&len>=12)||(classes>=2&&len>=16))?4:3;
      int barLight=level==1?0xffdc2626:level==2?0xffd97706:level==3?0xff0067d8:0xff0f7344;
      int barDark=level==1?0xffff7a82:level==2?0xffff9248:level==3?0xff6da4ff:0xff34d38b;
      for(int i=0;i<4;i++){
        bars[i].setBackground(i<level
            ?new ReferenceSurfaces.AdaptiveSurface(c,999,barLight,barDark)
            :new ReferenceSurfaces.AdaptiveSurface(c,999,0x18111827,0x1cffffff));
      }
      String msg;int ink;
      if(len==0){msg="需 10–256 位密码，本地 AES 加密";ink=ReferenceUi.secondaryInk();}
      else if(len<10){msg="密码过短 · 还差 "+(10-len)+" 位";ink=ReferenceUi.redInk();}
      else if(level==2){msg="强度一般 · 建议混合数字或符号";ink=ReferenceUi.amberInk();}
      else if(level==3){msg="强度良好";ink=ReferenceUi.brandBlue();}
      else{msg="高强度密码";ink=ReferenceUi.greenInk();}
      dot.setImageDrawable(new ReferenceSurfaces.HaloDotDrawable(c,ink));
      status.setText(msg);status.setTextColor(ink);
      counter.setText(len<10?(len+"/10+"):(len+"位"));
      counter.setTextColor(len>=10?ReferenceUi.inkPrimary():ReferenceUi.secondaryInk());
    }
  }

  /** Inline confirmation match row anchored directly beneath confirm-password field (zero green/red clash). */
  static class MatchStatus {
    final LinearLayout view;private final Context c;private final ImageView dot;private final TextView label;
    MatchStatus(Context c){
      this.c=c;
      view=DesignUi.row(c);view.setGravity(Gravity.CENTER_VERTICAL);
      view.setPadding(dp(c,16),0,dp(c,16),dp(c,12));
      dot=new ImageView(c);dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(c,10),dp(c,10));lp.setMarginEnd(dp(c,6));
      view.addView(dot,lp);
      label=ReferenceUi.crisp(ReferenceUi.workspaceText(c,"",12,ReferenceUi.secondaryInk(),false));
      label.setTypeface(ReferenceUi.TYPE_MEDIUM);label.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
      view.addView(label,new LinearLayout.LayoutParams(0,-2,1));
      view.setVisibility(View.GONE);
    }
    void update(CharSequence pwd,CharSequence repeat,boolean forceError){
      int len=pwd==null?0:pwd.length(),rlen=repeat==null?0:repeat.length();
      if(rlen==0&&!forceError){view.setVisibility(View.GONE);return;}
      boolean match=len>0&&rlen==len;
      for(int i=0;match&&i<len;i++)if(pwd.charAt(i)!=repeat.charAt(i))match=false;
      if(match&&len>=10){
        dot.setImageDrawable(new ReferenceSurfaces.HaloDotDrawable(c,ReferenceUi.greenInk()));
        label.setText("两次输入一致");label.setTextColor(ReferenceUi.greenInk());
        view.setVisibility(View.VISIBLE);
      }else if(!match||forceError){
        dot.setImageDrawable(new ReferenceSurfaces.HaloDotDrawable(c,ReferenceUi.redInk()));
        label.setText(forceError?"两次输入的密码不一致，请重新核对":"两次输入不一致");label.setTextColor(ReferenceUi.redInk());
        view.setVisibility(View.VISIBLE);
      }else{
        view.setVisibility(View.GONE);
      }
    }
  }

  /** Highlight case-insensitive query tokens in Mineral Cobalt + Bold for command search rows. */
  static CharSequence highlightMatch(String text,String query,int accentColor){
    if(text==null||text.isEmpty()||query==null)return text==null?"":text;
    String trimmed=query.trim();
    if(trimmed.isEmpty())return text;
    String lowText=text.toLowerCase(java.util.Locale.ROOT);
    android.text.SpannableString span=new android.text.SpannableString(text);
    boolean hit=false;
    for(String token:trimmed.toLowerCase(java.util.Locale.ROOT).split("\\s+")){
      if(token.isEmpty())continue;
      int from=0;
      while(from<lowText.length()){
        int at=lowText.indexOf(token,from);
        if(at<0)break;
        span.setSpan(new android.text.style.ForegroundColorSpan(accentColor),at,at+token.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        span.setSpan(new android.text.style.StyleSpan(Typeface.BOLD),at,at+token.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        hit=true;from=at+token.length();
      }
    }
    return hit?span:text;
  }

  /** Compact recessed live status strip with Halo LED for real-time telemetry readouts. */
  static class StatusStrip {
    final LinearLayout view;private final Context c;private final ImageView dot;final TextView label;
    StatusStrip(Context c,int initialTone,String initialText){
      this.c=c;
      view=DesignUi.row(c);view.setGravity(Gravity.CENTER_VERTICAL);
      view.setBackground(new ReferenceSurfaces.RecessedBoxDrawable(c,12f));
      view.setPadding(dp(c,16),dp(c,11),dp(c,16),dp(c,11));
      dot=new ImageView(c);dot.setImageDrawable(new ReferenceSurfaces.HaloDotDrawable(c,initialTone));
      dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(c,10),dp(c,10));lp.setMarginEnd(dp(c,8));
      view.addView(dot,lp);
      label=ReferenceUi.prose(ReferenceUi.workspaceText(c,initialText,ReferenceUi.ACTION_SIZE,ReferenceUi.inkPrimary(),false));
      label.setTypeface(ReferenceUi.TYPE_MEDIUM);
      label.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
      view.addView(label,new LinearLayout.LayoutParams(0,-2,1));
    }
    void update(int toneColor,String text){
      dot.setImageDrawable(new ReferenceSurfaces.HaloDotDrawable(c,toneColor));
      if(!text.contentEquals(label.getText()))label.setText(text);
    }
  }

  private static final java.util.Map<String,Integer> lastTabSelection=new java.util.HashMap<>();

  private static String tabKey(String prefix,String[] labels){
    StringBuilder sb=new StringBuilder(prefix);
    for(String l:labels)sb.append('|').append(l);
    return sb.toString();
  }

  static void attachSlidingThumb(View thumb,LinearLayout row,String key,int selected){
    Integer prevObj=lastTabSelection.put(key,selected);
    int prev=prevObj==null?-1:prevObj;
    animateSlidingThumb(thumb,row,prev,selected,0,0);
  }

  private static void animateSlidingThumb(View thumb,LinearLayout row,int prevIdx,int nextIdx,int insetH,int insetV){
    final boolean[] didSlide={false};
    final Runnable place=()->{
      if(nextIdx<0||nextIdx>=row.getChildCount())return;
      View target=row.getChildAt(nextIdx);
      int tw=Math.max(0,target.getWidth()-insetH*2);
      int th=Math.max(0,target.getHeight()-insetV*2);
      if(tw<=0||th<=0)return;
      int tx=target.getLeft()+insetH;
      int ty=target.getTop()+insetV;
      FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)thumb.getLayoutParams();
      if(lp.width!=tw||lp.height!=th||lp.topMargin!=ty){
        lp.width=tw;lp.height=th;lp.topMargin=ty;
        thumb.setLayoutParams(lp);
      }
      thumb.setVisibility(View.VISIBLE);
      if(!didSlide[0]&&prevIdx>=0&&prevIdx!=nextIdx&&prevIdx<row.getChildCount()&&ReferenceUi.animationsEnabled()){
        didSlide[0]=true;
        View from=row.getChildAt(prevIdx);
        int fx=from.getLeft()+insetH;
        int fw=Math.max(1,from.getWidth()-insetH*2);
        thumb.setTranslationX(fx);
        thumb.setPivotX(0f);
        thumb.setPivotY(th*.5f);
        thumb.setScaleX((float)fw/(float)tw);
        thumb.setScaleY(0.95f);
        thumb.animate().cancel();
        thumb.animate().translationX(tx).scaleX(1f).scaleY(1f)
            .setDuration(265).setInterpolator(ReferenceUi.SPRING_OUT).start();
      }else{
        didSlide[0]=true;
        thumb.animate().cancel();
        thumb.setTranslationX(tx);
        thumb.setScaleX(1f);
        thumb.setScaleY(1f);
      }
    };
    row.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
      if(r-l!=or-ol||b-t!=ob-ot||thumb.getVisibility()!=View.VISIBLE)v.post(place);
    });
    row.post(place);
  }

  /** Downloads and network share the unified Horology segmented rail and crisp elevated active thumb. */
  static LinearLayout workspaceTabs(Context c,String[] labels,int selected,java.util.function.IntConsumer choose){
    String key=tabKey("ws",labels);
    Integer prevObj=lastTabSelection.put(key,selected);
    int prev=prevObj==null?-1:prevObj;
    boolean overflow=c.getResources().getConfiguration().fontScale>=1.4f
        ||c.getResources().getConfiguration().screenWidthDp<360;
    FrameLayout stage=new FrameLayout(c);
    stage.setPadding(dp(c,3),dp(c,3),dp(c,3),dp(c,3));
    stage.setBackground(new ReferenceSurfaces.SegmentedTrackDrawable(c));
    View thumb=new View(c);
    thumb.setBackground(new ReferenceSurfaces.SegmentedThumbDrawable(c));
    thumb.setVisibility(View.INVISIBLE);
    thumb.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    stage.addView(thumb,new FrameLayout.LayoutParams(0,0));

    LinearLayout bar=DesignUi.row(c);bar.setBackgroundColor(Color.TRANSPARENT);
    for(int i=0;i<labels.length;i++){
      final int index=i;boolean active=i==selected;
      Button tab=ReferenceUi.link(c,labels[i],()->{ReferenceUi.hapticTick(bar);choose.accept(index);});
      tab.setTextSize(TypedValue.COMPLEX_UNIT_SP,13.5f);
      tab.setTextColor(active?ReferenceUi.inkPrimary():ReferenceUi.secondaryInk());
      tab.setTypeface(active?ReferenceUi.TYPE_SEMIBOLD:ReferenceUi.TYPE_MEDIUM);
      tab.setLetterSpacing(0.005f);ReferenceUi.crisp(tab);
      tab.setSelected(active);tab.setContentDescription(labels[i]);
      tab.setSingleLine(true);tab.setEllipsize(android.text.TextUtils.TruncateAt.END);
      tab.setMinWidth(0);tab.setMinimumWidth(0);tab.setMinHeight(dp(c,40));tab.setMinimumHeight(dp(c,40));
      tab.setBackground(new RippleDrawable(ColorStateList.valueOf(ReferenceUi.tone(0x10111827,0x1effffff)),
          new ColorDrawable(Color.TRANSPARENT),
          new ReferenceSurfaces.AdaptiveSurface(c,10,Color.WHITE,Color.WHITE)));
      tab.setPadding(dp(c,overflow?16:6),dp(c,8),dp(c,overflow?16:6),dp(c,8));
      LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(overflow?-2:0,-2,overflow?0:1);
      if(i>0)p.leftMargin=dp(c,2);bar.addView(tab,p);
    }
    stage.addView(bar,new FrameLayout.LayoutParams(-1,-2));
    animateSlidingThumb(thumb,bar,prev,selected,0,0);

    LinearLayout host=DesignUi.column(c);
    if(!overflow){
      host.addView(stage,new LinearLayout.LayoutParams(-1,-2));
      return host;
    }
    HorizontalScrollView scroll=new HorizontalScrollView(c);scroll.setHorizontalScrollBarEnabled(false);scroll.addView(stage);
    scroll.post(()->scroll.smoothScrollTo(Math.max(0,bar.getChildAt(selected).getLeft()-dp(c,12)),0));
    host.addView(scroll,new LinearLayout.LayoutParams(-1,-2));return host;
  }

  static LinearLayout tabs(Context c,String[] labels,int selected,java.util.function.IntConsumer click){
    String key=tabKey("seg",labels);
    Integer prevObj=lastTabSelection.put(key,selected);
    int prev=prevObj==null?-1:prevObj;
    boolean large=c.getResources().getConfiguration().fontScale>=1.4f;
    FrameLayout stage=new FrameLayout(c);
    stage.setPadding(dp(c,3),dp(c,3),dp(c,3),dp(c,3));
    stage.setBackground(new ReferenceSurfaces.SegmentedTrackDrawable(c));
    View thumb=new View(c);
    thumb.setBackground(new ReferenceSurfaces.SegmentedThumbDrawable(c));
    thumb.setVisibility(View.INVISIBLE);
    thumb.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    stage.addView(thumb,new FrameLayout.LayoutParams(0,0));

    LinearLayout bar=DesignUi.row(c);bar.setBackgroundColor(Color.TRANSPARENT);
    for(int i=0;i<labels.length;i++){
      final int n=i;boolean active=i==selected;Button b=ReferenceUi.button(c,labels[i],false,()->{ReferenceUi.hapticTick(bar);click.accept(n);});
      b.setTextSize(TypedValue.COMPLEX_UNIT_SP,13f);b.setTextColor(active?ReferenceUi.inkPrimary():ReferenceUi.secondaryInk());b.setSelected(active);b.setSingleLine(true);
      b.setTypeface(active?ReferenceUi.TYPE_SEMIBOLD:ReferenceUi.TYPE_MEDIUM);b.setLetterSpacing(0.005f);ReferenceUi.crisp(b);
      b.setBackground(new RippleDrawable(ColorStateList.valueOf(ReferenceUi.tone(0x10111827,0x1effffff)),new ColorDrawable(Color.TRANSPARENT),new ReferenceSurfaces.AdaptiveSurface(c,10,Color.WHITE,Color.WHITE)));
      b.setPadding(dp(c,large?14:6),dp(c,8),dp(c,large?14:6),dp(c,8));b.setMinHeight(dp(c,40));b.setMinimumHeight(dp(c,40));
      LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(large?-2:0,-2,large?0:1);if(i>0)p.setMarginStart(dp(c,2));bar.addView(b,p);
    }
    stage.addView(bar,new FrameLayout.LayoutParams(-1,-2));
    animateSlidingThumb(thumb,bar,prev,selected,0,0);

    LinearLayout host=DesignUi.column(c);
    if(!large){
      host.addView(stage,new LinearLayout.LayoutParams(-1,-2));
      return host;
    }
    HorizontalScrollView scroll=new HorizontalScrollView(c);scroll.setHorizontalScrollBarEnabled(false);scroll.addView(stage);scroll.post(()->scroll.smoothScrollTo(Math.max(0,bar.getChildAt(selected).getLeft()-dp(c,12)),0));
    host.addView(scroll,new LinearLayout.LayoutParams(-1,-2));return host;
  }

  static LinearLayout nav(Activity a,int selected,java.util.function.IntConsumer action,Button[] buttons){
    if(buttons==null)buttons=new Button[DesignUi.NAV.length];
    LinearLayout bar=DesignUi.column(a);bar.setPadding(dp(a,12),dp(a,10),dp(a,12),dp(a,12));bar.setGravity(Gravity.CENTER_HORIZONTAL);
    bar.setClipChildren(false);bar.setClipToPadding(false);
    int heightDp=navHeightDp(a),height=dp(a,heightDp),radius=(heightDp+1)/2;
    GlassDock dock=new GlassDock(a);dock.setPadding(dp(a,5),dp(a,2),dp(a,5),dp(a,2));
    dock.setBackground(DesignUi.glass(a,radius));GlassMotion.press(dock,false);
    FrameLayout reading=new FrameLayout(a){
      @Override protected int[] onCreateDrawableState(int extraSpace){return GlassMotion.childState(this,super.onCreateDrawableState(extraSpace+1));}
      @Override public void onVisibilityAggregated(boolean visible){super.onVisibilityAggregated(visible);if(!visible)GlassMotion.reset(this);}
    };
    reading.setBackground(DesignUi.glass(a,radius));GlassMotion.press(reading,true);
    for(int i=0;i<DesignUi.NAV.length;i++){
      final int n=i;Button b=ReferenceUi.link(a,DesignUi.NAV[i],()->action.accept(n));b.setTextSize(12);b.setGravity(Gravity.CENTER);
      b.setSingleLine(false);b.setMaxLines(1);b.setHorizontallyScrolling(false);b.setEllipsize(null);
      b.setIncludeFontPadding(true);if(Build.VERSION.SDK_INT>=28)b.setFallbackLineSpacing(true);
      b.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));
      b.setMinWidth(dp(a,48));b.setMinimumWidth(dp(a,48));
      b.setPadding(dp(a,2),dp(a,8),dp(a,2),dp(a,8));
      b.setContentDescription(i==WorkspaceNavigation.READING?"进入专注阅读模式":DesignUi.NAV[i]);
      int iconDp=i==0?20:22,iconSize=dp(a,iconDp);
      Ui.Icon icon=new Ui.Icon(DesignUi.GLYPHS[i],DesignUi.GLASS_MUTED);icon.setBounds(0,0,iconSize,iconSize);
      b.setCompoundDrawables(null,icon,null,null);b.setCompoundDrawablePadding(dp(a,24-iconDp));
      b.addOnLayoutChangeListener((v,l,t,r,bottom,ol,ot,or,ob)->centerDockContents((Button)v));
      b.setBackground(navFeedback(a,i==WorkspaceNavigation.READING,radius));
      if(i==WorkspaceNavigation.READING){
        reading.addView(b,new FrameLayout.LayoutParams(-1,-1));
        ((DesignUi.ActionButton)b).pressedSurface(reading);
      }else{
        dock.addView(b,new LinearLayout.LayoutParams(0,-1,1));
        ((DesignUi.ActionButton)b).pressedSurface(dock);
      }
      buttons[i]=b;
    }
    GlassNavigationRow row=new GlassNavigationRow(a,dock,reading,height);
    bar.addView(row,new LinearLayout.LayoutParams(-1,-2));markNav(buttons,selected);return bar;
  }

  /** Native workspaces use all five destinations; callbacks carry AppHub page IDs. */
  static LinearLayout workspaceNav(Activity a,int page,java.util.function.IntConsumer action,Button[] buttons){
    if(buttons==null)buttons=new Button[WORKSPACE_PAGES.length];
    if(buttons.length!=WORKSPACE_PAGES.length)throw new IllegalArgumentException("Five workspace buttons required");
    int heightDp=navHeightDp(a),radius=(heightDp+1)/2;
    GlassDock dock=new GlassDock(a,true);dock.setPadding(dp(a,5),dp(a,2),dp(a,5),dp(a,2));
    LinearLayout bar=new WorkspaceNavBar(a,dock,dp(a,heightDp));bar.setPadding(dp(a,12),dp(a,10),dp(a,12),dp(a,12));
    bar.setClipChildren(false);bar.setClipToPadding(false);
    dock.setBackground(DesignUi.glass(a,radius));GlassMotion.press(dock,false);
    for(int i=0;i<WORKSPACE_PAGES.length;i++){
      final int destination=WORKSPACE_PAGES[i];
      Button b=ReferenceUi.link(a,WORKSPACE_LABELS[i],()->action.accept(destination));b.setTextSize(12);b.setGravity(Gravity.CENTER);
      b.setSingleLine(false);b.setMaxLines(2);b.setHorizontallyScrolling(false);b.setEllipsize(null);
      b.setIncludeFontPadding(true);if(Build.VERSION.SDK_INT>=28)b.setFallbackLineSpacing(true);
      b.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));
      b.setMinWidth(dp(a,48));b.setMinimumWidth(dp(a,48));b.setContentDescription(WORKSPACE_LABELS[i]);
      int iconDp=destination==AppHub.CHAT?20:22,iconSize=dp(a,iconDp);
      Ui.Icon icon=new Ui.Icon(WORKSPACE_GLYPHS[i],DesignUi.GLASS_MUTED);icon.setBounds(0,0,iconSize,iconSize);
      b.setCompoundDrawables(null,icon,null,null);b.setCompoundDrawablePadding(dp(a,24-iconDp));
      b.addOnLayoutChangeListener((v,l,t,r,bottom,ol,ot,or,ob)->centerDockContents((Button)v));
      b.setBackground(navFeedback(a,false,radius));b.setPadding(dp(a,2),dp(a,8),dp(a,2),dp(a,8));
      dock.addView(b,new LinearLayout.LayoutParams(0,-1,1));
      ((DesignUi.ActionButton)b).pressedSurface(dock);buttons[i]=b;
    }
    markWorkspaceNav(buttons,page);return bar;
  }

  /** Equal destinations keep the system text size and grow for wrapped labels. */
  private static final class WorkspaceNavBar extends LinearLayout {
    private final GlassDock dock;private final int minimumHeight,verticalPadding;
    WorkspaceNavBar(Context c,GlassDock dock,int minimumHeight){
      super(c);this.dock=dock;this.minimumHeight=minimumHeight;verticalPadding=dp(c,16);
      setOrientation(VERTICAL);setGravity(Gravity.CENTER_HORIZONTAL);addView(dock,new LinearLayout.LayoutParams(-1,minimumHeight));
    }
    @Override protected void onMeasure(int widthSpec,int heightSpec){
      // Keep the five destinations within thumb reach on wide workspaces.
      int available=Math.max(0,MeasureSpec.getSize(widthSpec)-getPaddingLeft()-getPaddingRight());
      int preferred=dp(getContext(),Math.round(420*Math.max(1f,getResources().getConfiguration().fontScale)));
      dock.getLayoutParams().width=available>preferred?preferred:LayoutParams.MATCH_PARENT;
      super.onMeasure(widthSpec,heightSpec);
      int count=dock.getChildCount();if(count==0)return;
      int columnWidth=Math.max(0,(dock.getMeasuredWidth()-dock.getPaddingLeft()-dock.getPaddingRight())/count);
      int height=minimumHeight;
      for(int i=0;i<count;i++){
        View button=dock.getChildAt(i);
        button.measure(MeasureSpec.makeMeasureSpec(columnWidth,MeasureSpec.EXACTLY),
          MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
        int content=button.getMeasuredHeight()-button.getPaddingTop()-button.getPaddingBottom();
        height=Math.max(height,content+verticalPadding+dock.getPaddingTop()+dock.getPaddingBottom());
      }
      dock.getLayoutParams().height=height;
      super.onMeasure(widthSpec,heightSpec);
    }
  }

  static void markWorkspaceNav(Button[] tabs,int page){
    int position=-1;
    for(int i=0;i<WORKSPACE_PAGES.length;i++)if(WORKSPACE_PAGES[i]==page){position=i;break;}
    markNav(tabs,position);
  }

  private static int navHeightDp(Context c){return Math.max(72,(int)Math.ceil(50+22*c.getResources().getConfiguration().fontScale));}

  private static Drawable navFeedback(Context context,boolean reading,int readingRadius){
    int radius=reading?readingRadius:23;
    Drawable content;
    if(reading){
      GradientDrawable wash=new GradientDrawable();wash.setCornerRadius(dp(context,radius));
      int selectedWash=(DesignUi.BLUE&0x00ffffff)|(AppAppearance.dark()?0x16000000:0x0e000000);
      wash.setColor(new ColorStateList(new int[][]{{android.R.attr.state_selected},{}},new int[]{selectedWash,Color.TRANSPARENT}));
      content=wash;
    }else content=new ColorDrawable(Color.TRANSPARENT);
    return new InsetDrawable(content,dp(context,LiquidGlassDrawable.INSET_DP+1)){
      @Override public boolean getPadding(Rect padding){padding.setEmpty();return false;}
    };
  }

  private static void centerDockContents(Button b){
    Drawable icon=b.getCompoundDrawables()[1];Layout label=b.getLayout();
    if(icon==null||label==null||b.getHeight()==0)return;
    int block=icon.getBounds().height()+b.getCompoundDrawablePadding()+label.getHeight();
    int spare=Math.max(0,b.getHeight()-block),top=spare/2,bottom=spare-top;
    if(b.getPaddingTop()!=top||b.getPaddingBottom()!=bottom)b.setPadding(dp(b.getContext(),2),top,dp(b.getContext(),2),bottom);
  }

  static void markNav(Button[] tabs,int selected){
    if(tabs==null)return;
    GlassDock dock=null;
    int activeBlue=ReferenceUi.brandBlue();
    for(int i=0;i<tabs.length;i++){
      Button b=tabs[i];if(b==null)continue;boolean active=i==selected;
      boolean newlyActive=active&&!b.isSelected();
      int ink=active?DesignUi.GLASS_INK:DesignUi.GLASS_MUTED;
      b.setSelected(active);b.setTextColor(ink);
      b.setTypeface(active?ReferenceUi.TYPE_SEMIBOLD:ReferenceUi.TYPE_MEDIUM);
      ReferenceUi.crisp(b);
      Drawable icon=b.getCompoundDrawables()[1];if(icon instanceof Ui.Icon){((Ui.Icon)icon).color=active?activeBlue:DesignUi.GLASS_MUTED;((Ui.Icon)icon).solid=active;}b.invalidate();
      if(newlyActive&&b.isLaidOut()&&ReferenceUi.animationsEnabled()){
        b.animate().cancel();
        b.setScaleX(0.91f);b.setScaleY(0.91f);
        b.animate().scaleX(1f).scaleY(1f).setDuration(215).setInterpolator(ReferenceUi.SPRING_BOUNCE).start();
      }
      if(b.getParent() instanceof GlassDock)dock=(GlassDock)b.getParent();
    }
    if(dock!=null)dock.selectionChanged();
  }
}
