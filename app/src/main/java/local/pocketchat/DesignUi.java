package local.pocketchat;

import android.app.*;import android.content.*;import android.content.res.ColorStateList;import android.graphics.*;import android.graphics.drawable.*;import android.os.*;import android.view.*;import android.widget.*;import java.util.*;

/** Native design system. Website content and network/identity policies are not restyled here. */
final class DesignUi {
  static int BG=0xfff4f7fb,CARD=0xffffffff,FIELD=0xfff8fafc,LINE=0xffe0e7f0,TEXT=0xff172033,MUTED=0xff64748b,BLUE=0xff2468f2,CYAN=0xff2468f2,PURPLE=0xff2468f2,GREEN=0xff16845b,RED=0xffc93747;
  // Glass controls need a near-black foreground above their bright rim.
  static int GLASS_INK=TEXT,GLASS_MUTED=(TEXT&0x00ffffff)|0xd6000000;
  static final String[] NAV={"环境","网络","下载","阅读"},GLYPHS={"window","globe","download","book"};
  static int dp(Context c,int n){return Ui.dp(c,n);}
  static TextView text(Context c,String value,int size,int color){TextView v=new TextView(c);v.setText(value);v.setTextSize(size);v.setTextColor(AppAppearance.text(color));v.setIncludeFontPadding(false);v.setLineSpacing(dp(c,3),1);return v;}
  /** Keep short action words intact in read-only copy; never alter editable values. */
  static void readable(TextView label,String value,String... words){
    if(label instanceof EditText)throw new IllegalArgumentException("Read-only text required");
    String plain=value==null?"":value,display=plain;
    for(String word:words){
      if(word==null||word.isEmpty())continue;
      StringBuilder joined=new StringBuilder();
      for(int offset=0;offset<word.length();){if(joined.length()>0)joined.append('\u2060');int point=word.codePointAt(offset);joined.appendCodePoint(point);offset+=Character.charCount(point);}
      display=display.replace(word,joined.toString());
    }
    label.setText(display);label.setContentDescription(plain);
  }
  static GradientDrawable surface(Context c,int color,int radius,int stroke){GradientDrawable d=Ui.shape(c,color,radius);d.setStroke(dp(c,1),stroke);return d;}
  static GradientDrawable gradient(Context c){return surface(c,0xff1268ff,14,Color.TRANSPARENT);}
  static Drawable glass(Context c,int radius){
    // The mask only bounds touch feedback; it is never a backing plate. Match
    // the optical body's inset so the ripple does not color its outer shadow.
    GradientDrawable mask=new GradientDrawable();mask.setColor(Color.WHITE);
    mask.setCornerRadius(dp(c,Math.max(0,radius-LiquidGlassDrawable.INSET_DP)));
    InsetDrawable opticalMask=new InsetDrawable(mask,dp(c,LiquidGlassDrawable.INSET_DP)){
      // The optical inset must not replace the view's existing content padding.
      @Override public boolean getPadding(Rect padding){padding.setEmpty();return false;}
    };
    return new AppAppearance.GlassRipple(new AppAppearance.Glass(c,radius),opticalMask);
  }
  static void chrome(Activity a){AppAppearance.window(a.getWindow());}
  static LinearLayout column(Context c){LinearLayout v=new LinearLayout(c);v.setOrientation(LinearLayout.VERTICAL);return v;}
  static LinearLayout row(Context c){LinearLayout v=new LinearLayout(c);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
  static LinearLayout card(Context c){LinearLayout box=column(c);box.setPadding(dp(c,16),dp(c,14),dp(c,16),dp(c,12));box.setBackground(surface(c,CARD,18,Color.TRANSPARENT));return box;}
  static LinearLayout group(Context c){LinearLayout box=column(c);box.setBackground(surface(c,CARD,18,Color.TRANSPARENT));box.setClipToOutline(true);return box;}
  static void groupedRow(LinearLayout group,View row){
    Context c=group.getContext();
    if(group.getChildCount()>0){View line=new View(c);line.setBackgroundColor(LINE);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,Math.max(1,dp(c,1)/2));p.leftMargin=dp(c,60);p.rightMargin=dp(c,16);group.addView(line,p);}
    group.addView(row,new LinearLayout.LayoutParams(-1,-2));
  }
  static ArrayAdapter<String> spinnerAdapter(Context c,String[] labels){return new ArrayAdapter<String>(c,android.R.layout.simple_spinner_dropdown_item,labels){
    TextView style(android.view.View view){TextView text=(TextView)view;text.setTextColor(TEXT);text.setTextSize(15);text.setSingleLine(false);text.setMaxLines(3);text.setMinHeight(dp(c,48));text.setGravity(Gravity.CENTER_VERTICAL);text.setPadding(dp(c,12),dp(c,10),dp(c,28),dp(c,10));return text;}
    @Override public android.view.View getView(int position,android.view.View reused,android.view.ViewGroup parent){return style(super.getView(position,reused,parent));}
    @Override public android.view.View getDropDownView(int position,android.view.View reused,android.view.ViewGroup parent){return style(super.getDropDownView(position,reused,parent));}
  };}
  static void addCard(LinearLayout parent,View card){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(parent.getContext(),10);parent.addView(card,p);}
  @android.annotation.SuppressLint("AppCompatCustomView")
  static final class ActionButton extends Button {
    private View pressedSurface;
    private float[] surfaceHotspot;
    ActionButton(Context c){super(c);}
    @Override public void setEnabled(boolean enabled){super.setEnabled(enabled);setAlpha(enabled?1f:.45f);}
    /** Optional visual parent; ordinary buttons keep their existing behavior. */
    void pressedSurface(View surface){
      if(pressedSurface==surface)return;
      View previous=pressedSurface;pressedSurface=surface;
      if(previous!=null)previous.refreshDrawableState();
      forwardPressedState();
    }
    boolean hasPressedSurface(View surface){return pressedSurface==surface;}
    @Override protected void drawableStateChanged(){
      super.drawableStateChanged();forwardPressedState();
      // A delayed native release can arrive after the reading action hides the bar.
      if(!isShown()||getWindowVisibility()!=VISIBLE){
        GlassMotion.reset(this);resetHiddenSurface();
      }
    }
    private void forwardPressedState(){
      // The parent derives one material state from every bound child. A late
      // release from one button cannot clear a different button's native press.
      if(pressedSurface!=null)pressedSurface.refreshDrawableState();
    }
    @Override public void drawableHotspotChanged(float x,float y){
      super.drawableHotspotChanged(x,y);
      if(pressedSurface!=null&&getParent()==pressedSurface){
        if(surfaceHotspot==null)surfaceHotspot=new float[2];
        surfaceHotspot[0]=x;surfaceHotspot[1]=y;getMatrix().mapPoints(surfaceHotspot);
        pressedSurface.drawableHotspotChanged(surfaceHotspot[0]+getLeft()-pressedSurface.getScrollX(),surfaceHotspot[1]+getTop()-pressedSurface.getScrollY());
      }
    }
    @Override public void onVisibilityAggregated(boolean visible){
      super.onVisibilityAggregated(visible);forwardPressedState();
      if(!visible){GlassMotion.reset(this);resetHiddenSurface();}
    }
    private void resetHiddenSurface(){
      if(pressedSurface!=null&&(!pressedSurface.isShown()||pressedSurface.getWindowVisibility()!=VISIBLE))GlassMotion.reset(pressedSurface);
    }
    @Override protected void onDetachedFromWindow(){
      if(pressedSurface!=null)setPressed(false);
      super.onDetachedFromWindow();forwardPressedState();
    }
  }
  static int actionWidth(Button button,int minimumDp){return Math.max(dp(button.getContext(),minimumDp),(int)Math.ceil(button.getPaint().measureText(button.getText().toString()))+button.getCompoundPaddingLeft()+button.getCompoundPaddingRight()+dp(button.getContext(),2));}
  static Button button(Context c,String title,boolean primary,Runnable action){
    Button b=new ActionButton(c);b.setText(title);b.setAllCaps(false);b.setTextSize(14);b.setIncludeFontPadding(false);
    boolean destructive=title.startsWith("删除")||title.startsWith("清空")||title.equals("放弃修改");
    b.setTextColor(primary?Color.WHITE:destructive?RED:TEXT);b.setMinWidth(0);b.setMinimumWidth(0);
    b.setMinHeight(dp(c,48));b.setMinimumHeight(dp(c,48));
    b.setPadding(dp(c,12),dp(c,6),dp(c,12),dp(c,6));b.setStateListAnimator(null);
    b.setBackground(new RippleDrawable(ColorStateList.valueOf(primary?0x33ffffff:0x182563eb),primary?(destructive?surface(c,RED,14,Color.TRANSPARENT):gradient(c)):surface(c,FIELD,14,Color.TRANSPARENT),surface(c,Color.WHITE,14,Color.TRANSPARENT)));
    b.setOnClickListener(v->action.run());b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));return b;
  }
  static void action(LinearLayout box,String label,boolean primary,Runnable run){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(box.getContext(),10);box.addView(button(box.getContext(),label,primary,run),p);}
  static void feedback(Activity a,String message){if(a instanceof MainActivity)((MainActivity)a).status(message);else SavedFileActions.problem(a,message);}
  static Runnable protectEdits(Activity a,AlertDialog dialog,java.util.function.BooleanSupplier dirty){
    final ReferenceUi.Modal[] prompt={null};
    Runnable close=()->{
      if(!dirty.getAsBoolean()){dialog.dismiss();return;}
      if(prompt[0]!=null&&prompt[0].isShowing())return;
      ReferenceUi.Modal confirm=new ReferenceUi.Modal(a,"保留正在填写的内容？").hideClose();
      confirm.body.addView(ReferenceUi.modalWarning(a,"file","当前修改尚未保存","继续编辑可保留本次填写；放弃修改后会退出此表单。"),new LinearLayout.LayoutParams(-1,-2));
      confirm.buttons("放弃修改",()->{confirm.dismiss();dialog.dismiss();},"继续编辑",confirm::dismiss);
      prompt[0]=confirm;confirm.show();
    };
    dialog.setCanceledOnTouchOutside(false);
    dialog.setOnKeyListener((d,key,event)->{if(key!=KeyEvent.KEYCODE_BACK)return false;if(event.getAction()==KeyEvent.ACTION_UP)close.run();return true;});
    dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v->close.run());return close;
  }
  static void empty(LinearLayout box,String title,String detail,String action,Runnable run){
    Context c=box.getContext();LinearLayout card=card(c);card.setPadding(dp(c,20),dp(c,28),dp(c,20),dp(c,24));ImageView mark=icon(c,"tray",MUTED,44);card.addView(mark);TextView h=text(c,title,17,TEXT);h.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));h.setPadding(0,dp(c,16),0,0);card.addView(h);note(card,detail);
    if(run!=null)action(card,action,false,run);addCard(box,card);
  }
  static LinearLayout progress(Context c,String title,String detail){
    LinearLayout card=card(c),row=row(c);ProgressBar spinner=new ProgressBar(c);spinner.setIndeterminateTintList(ColorStateList.valueOf(BLUE));
    row.addView(spinner,new LinearLayout.LayoutParams(dp(c,24),dp(c,24)));TextView label=text(c,title,14,TEXT);label.setPadding(dp(c,12),0,0,0);label.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    row.addView(label,new LinearLayout.LayoutParams(0,-2,1));card.addView(row);if(!detail.isEmpty())note(card,detail);return card;
  }
  static LinearLayout modalProgress(Context c,String title,String detail){
    LinearLayout card=ReferenceUi.modalGroup(c),row=row(c);card.setPadding(dp(c,16),dp(c,14),dp(c,16),dp(c,14));
    ProgressBar spinner=new ProgressBar(c);spinner.setIndeterminateTintList(ColorStateList.valueOf(ReferenceUi.brandAccent()));
    row.addView(spinner,new LinearLayout.LayoutParams(dp(c,20),dp(c,20)));
    TextView label=ReferenceUi.crisp(ReferenceUi.workspaceText(c,title,15,TEXT,true));label.setTypeface(ReferenceUi.TYPE_SEMIBOLD);label.setPadding(dp(c,12),0,0,0);label.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    row.addView(label,new LinearLayout.LayoutParams(0,-2,1));card.addView(row);
    if(!detail.isEmpty()){
      TextView sub=ReferenceUi.workspaceText(c,detail,ReferenceUi.SECONDARY_SIZE,MUTED,false);
      ReferenceUi.balancedBreaks(sub);
      sub.setPadding(dp(c,32),dp(c,6),0,0);card.addView(sub,new LinearLayout.LayoutParams(-1,-2));
    }
    return card;
  }
  static void rebuild(LinearLayout box,boolean preserveScroll,Runnable render){
    ViewParent parent=box.getParent();ScrollView scroll=parent instanceof ScrollView?(ScrollView)parent:null;
    int y=preserveScroll&&scroll!=null?scroll.getScrollY():0;Object renderToken=new Object();box.setTag(renderToken);
    box.removeAllViews();render.run();if(scroll!=null)scroll.post(()->{if(box.getTag()==renderToken)scroll.scrollTo(0,y);});
  }
  static TextView badge(Context c,String label,int color){TextView t=text(c,label,11,color);t.setTypeface(ReferenceUi.TYPE_SEMIBOLD);t.setLetterSpacing(0.025f);ReferenceUi.crisp(t);t.setGravity(Gravity.CENTER);t.setPadding(dp(c,8),dp(c,4),dp(c,8),dp(c,4));t.setBackground(surface(c,(color&0x00ffffff)|0x14000000,7,Color.TRANSPARENT));return t;}
  static void note(LinearLayout box,String s){TextView t=text(box.getContext(),s,13,MUTED);t.setPadding(0,dp(box.getContext(),10),0,dp(box.getContext(),6));box.addView(t);}
  static ImageView icon(Context c,String glyph,int color,int size){ImageView v=new ImageView(c);v.setImageDrawable(new Ui.Icon(glyph,color));v.setPadding(dp(c,7),dp(c,7),dp(c,7),dp(c,7));v.setBackground(surface(c,(color&0xffffff)|0x11000000,10,Color.TRANSPARENT));v.setLayoutParams(new LinearLayout.LayoutParams(dp(c,size),dp(c,size)));return v;}
  static LinearLayout setting(Context c,String glyph,String title,String detail,String tag,Runnable action){
    LinearLayout r=row(c);r.setMinimumHeight(dp(c,58));r.setPadding(dp(c,16),dp(c,12),dp(c,14),dp(c,12));
    ImageView icon=new ImageView(c);icon.setImageDrawable(new ReferenceUi.IconTileDrawable(c,glyph,30,false,false));
    icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    r.addView(icon,new LinearLayout.LayoutParams(dp(c,30),dp(c,30)));
    LinearLayout labels=column(c);labels.setPadding(dp(c,12),0,dp(c,10),0);
    // Keep enlarged Chinese labels readable without shrinking the chosen font.
    TextView heading=ReferenceUi.workspaceText(c,title,15,TEXT,true);ReferenceUi.balancedBreaks(heading);labels.addView(heading);
    if(!detail.isEmpty()){String display=c.getResources().getConfiguration().fontScale>=1.4f?detail.replace(" · ","\n"):detail;TextView sub=ReferenceUi.workspaceText(c,display,ReferenceUi.SECONDARY_SIZE,MUTED,false);sub.setContentDescription(detail);sub.setFontFeatureSettings("tnum");ReferenceUi.balancedBreaks(sub);sub.setPadding(0,dp(c,3),0,0);labels.addView(sub);}
    r.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
    if(!tag.isEmpty())r.addView(badge(c,tag,MUTED));
    else if(action!=null){ImageView arrow=new ImageView(c);arrow.setImageDrawable(new Ui.Icon("chevron-right",ReferenceUi.chevronInk()));arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);r.addView(arrow,new LinearLayout.LayoutParams(dp(c,14),dp(c,14)));}
    r.setBackground(new RippleDrawable(ColorStateList.valueOf(ReferenceUi.tone(0x140067d8,0x2682b3ff)),new ColorDrawable(Color.TRANSPARENT),new ColorDrawable(Color.WHITE)));
    if(action!=null){r.setClickable(true);r.setFocusable(true);r.setOnClickListener(v->action.run());}return r;
  }
  static void field(LinearLayout box,String title,String value){
    Context c=box.getContext();LinearLayout row=row(c);boolean large=c.getResources().getConfiguration().fontScale>=1.4f;row.setOrientation(large?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);row.setGravity(Gravity.TOP);row.setBaselineAligned(!large);row.setPadding(0,dp(c,10),0,dp(c,10));
    TextView name=ReferenceUi.workspaceText(c,title,ReferenceUi.ACTION_SIZE,ReferenceUi.specKeyInk(),false);name.setTypeface(ReferenceUi.TYPE_REGULAR);if(!large)name.setPaddingRelative(0,0,dp(c,10),0);row.addView(name,new LinearLayout.LayoutParams(large?-1:dp(c,92),-2));
    TextView val=ReferenceUi.workspaceText(c,value,ReferenceUi.BODY_SIZE,ReferenceUi.inkPrimary(),false);val.setTypeface(ReferenceUi.TYPE_MEDIUM);ReferenceUi.tabular(val);val.setTextIsSelectable(true);if(large)val.setPadding(0,dp(c,4),0,0);row.addView(val,new LinearLayout.LayoutParams(large?-1:0,-2,large?0:1));box.addView(row);
  }
  static EditText input(LinearLayout box,String title,String value,String hint){
    Context c=box.getContext();
    TextView label=ReferenceUi.workspaceText(c,title,ReferenceUi.ACTION_SIZE,ReferenceUi.secondaryInk(),true);
    label.setTypeface(ReferenceUi.TYPE_SEMIBOLD);label.setLetterSpacing(0.015f);ReferenceUi.crisp(label);
    label.setPadding(dp(c,2),dp(c,14),dp(c,2),dp(c,6));
    if(!title.isEmpty())box.addView(label);
    EditText e=new EditText(c);e.setSingleLine(true);NativeControls.prepare(e);
    e.setTextSize(15);e.setTextColor(ReferenceUi.inkPrimary());e.setHintTextColor(ReferenceUi.secondaryInk());
    e.setPadding(dp(c,14),dp(c,11),dp(c,14),dp(c,11));e.setMinHeight(dp(c,46));
    e.setBackground(new ReferenceUi.FieldWell(c));
    e.setContentDescription(title);label.setLabelFor(e.getId());
    e.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_NEXT);
    e.setText(value);e.setHint(hint);
    box.addView(e,new LinearLayout.LayoutParams(-1,-2));return e;
  }
  static void visiblePassword(EditText input){
    Context c=input.getContext();LinearLayout parent=(LinearLayout)input.getParent();int index=parent.indexOfChild(input);ViewGroup.LayoutParams layout=input.getLayoutParams();
    input.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
    input.setImeOptions(input.getImeOptions()|android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
    input.setTransformationMethod(null);
    parent.removeView(input);FrameLayout row=new FrameLayout(c);parent.addView(row,index,layout);
    input.setPadding(input.getPaddingLeft(),input.getPaddingTop(),dp(c,68),input.getPaddingBottom());row.addView(input,new FrameLayout.LayoutParams(-1,-2));
    Button toggle=ReferenceUi.link(c,"隐藏",()->{});toggle.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,13f);toggle.setTypeface(ReferenceUi.TYPE_SEMIBOLD);ReferenceUi.crisp(toggle);toggle.setTextColor(ReferenceUi.brandBlue());toggle.setContentDescription("隐藏密码");
    toggle.setOnClickListener(v->{
      ReferenceUi.hapticTick(v);
      int start=input.getSelectionStart(),end=input.getSelectionEnd();boolean hide=input.getTransformationMethod()==null;
      input.setTransformationMethod(hide?android.text.method.PasswordTransformationMethod.getInstance():null);
      if(start>=0&&end>=0)input.setSelection(Math.min(start,input.length()),Math.min(end,input.length()));
      toggle.setText(hide?"显示":"隐藏");toggle.setContentDescription(hide?"显示密码":"隐藏密码");
    });
    row.addView(toggle,new FrameLayout.LayoutParams(dp(c,60),-1,Gravity.END|Gravity.CENTER_VERTICAL));
  }
  static EditText searchInput(LinearLayout parent,String hint){
    Context c=parent.getContext();EditText input=new EditText(c);input.setSingleLine(true);
    NativeControls.prepare(input);input.setContentDescription("");input.setText("");input.setHint(hint);
    FrameLayout host=new FrameLayout(c);host.addView(input,new FrameLayout.LayoutParams(-1,-2));
    Ui.Icon search=new Ui.Icon("search",MUTED);search.setBounds(0,0,dp(c,18),dp(c,18));input.setCompoundDrawables(search,null,null,null);input.setCompoundDrawablePadding(dp(c,8));input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
    Button clear=ReferenceUi.iconButton(c,"close","清除搜索内容",()->input.setText(""));clear.setVisibility(View.GONE);host.addView(clear,new FrameLayout.LayoutParams(dp(c,48),dp(c,48),Gravity.END|Gravity.CENTER_VERTICAL));
    input.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void afterTextChanged(android.text.Editable value){}public void onTextChanged(CharSequence s,int start,int before,int count){clear.setVisibility(s.length()==0?View.GONE:View.VISIBLE);input.setPadding(input.getPaddingLeft(),input.getPaddingTop(),dp(c,s.length()==0?14:52),input.getPaddingBottom());}});
    parent.addView(host,new LinearLayout.LayoutParams(-1,-2));return input;
  }
  static LinearLayout tabs(Context c,String[] labels,int selected,java.util.function.IntConsumer onClick){return ReferenceUi.tabs(c,labels,selected,onClick);}
  static LinearLayout nav(Activity a,int selected,java.util.function.IntConsumer action,Button[] buttons){return ReferenceUi.nav(a,selected,action,buttons);}
  static LinearLayout workspaceNav(Activity a,int page,java.util.function.IntConsumer action,Button[] buttons){return ReferenceUi.workspaceNav(a,page,action,buttons);}
  static void markNav(Activity a,Button[] tabs,int selected){ReferenceUi.markNav(tabs,selected);}
  static LinearLayout screen(Activity a){chrome(a);LinearLayout root=column(a);root.setFitsSystemWindows(true);root.setBackground(new Stars(a));return root;}
  static LinearLayout body(Activity a,LinearLayout root,String title,Runnable back){
    return body(a,root,title,"",back);
  }
  static LinearLayout body(Activity a,LinearLayout root,String title,String subtitle,Runnable back){
    root.setClipChildren(false);root.setClipToPadding(false);
    root.setBackgroundColor(ReferenceUi.canvasBg());
    LinearLayout box=column(a);box.setPadding(dp(a,16),dp(a,8),dp(a,16),dp(a,24));
    ScrollView scroll=new ScrollView(a);scroll.setFillViewport(true);scroll.setClipToPadding(false);NativeControls.prepare(scroll);
    scroll.addView(box);
    FrameLayout head=ReferenceUi.horologyHeader(a,title,subtitle,back,scroll);
    root.addView(head,new LinearLayout.LayoutParams(-1,-2));
    root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));return box;
  }
  static void section(LinearLayout box,String title,String detail){TextView h=text(box.getContext(),title,13,MUTED);h.setPadding(dp(box.getContext(),16),dp(box.getContext(),22),dp(box.getContext(),16),dp(box.getContext(),8));h.setAccessibilityHeading(true);box.addView(h);if(!detail.isEmpty())note(box,detail);}
  static void scope(MainActivity a,LinearLayout box){
    LinearLayout row=row(a);TextView label=text(a,"环境 · "+Profiles.display(a,Profiles.slot(a)),13,MUTED);label.setSingleLine(true);label.setEllipsize(android.text.TextUtils.TruncateAt.END);
    row.addView(label,new LinearLayout.LayoutParams(0,-2,1));Button change=button(a,"切换",false,()->a.startActivity(new Intent(a,WindowHomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)));
    change.setTextSize(12);row.addView(change,new LinearLayout.LayoutParams(dp(a,64),dp(a,48)));box.addView(row);
  }
  static void route(LinearLayout box,String entrance,String exit){
    Context c=box.getContext();LinearLayout route=ReferenceUi.modalGroup(c);
    String[] labels={"入口","固定出口","目的地"},values={entrance,exit,"ChatGPT"},icons={"globe","lock","chat"};
    for(int i=0;i<labels.length;i++){
      if(i>0)route.addView(ReferenceUi.modalDivider(c,56));
      LinearLayout stage=row(c);stage.setPadding(dp(c,16),dp(c,11),dp(c,16),dp(c,11));
      ImageView icon=new ImageView(c);icon.setImageDrawable(new ReferenceUi.IconTileDrawable(c,icons[i],28,false,false));
      icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      stage.addView(icon,new LinearLayout.LayoutParams(dp(c,28),dp(c,28)));
      LinearLayout content=column(c);content.setPadding(dp(c,12),0,0,0);
      content.addView(ReferenceUi.workspaceText(c,labels[i],ReferenceUi.SECONDARY_SIZE,MUTED,false));
      TextView name=ReferenceUi.workspaceText(c,values[i],ReferenceUi.BODY_SIZE,TEXT,true);
      name.setMaxLines(3);name.setEllipsize(android.text.TextUtils.TruncateAt.END);name.setFontFeatureSettings("tnum");name.setPadding(0,dp(c,2),0,0);
      content.addView(name);stage.addView(content,new LinearLayout.LayoutParams(0,-2,1));route.addView(stage);
    }
    LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(c,10);box.addView(route,p);
  }
  static AlertDialog message(Activity a,String title,String text){
    LinearLayout wrap=column(a);wrap.setPadding(dp(a,20),dp(a,8),dp(a,20),dp(a,8));
    LinearLayout card=ReferenceUi.modalGroup(a);card.setPadding(dp(a,16),dp(a,14),dp(a,16),dp(a,14));
    TextView body=ReferenceUi.prose(ReferenceUi.workspaceText(a,text,ReferenceUi.BODY_SIZE,TEXT,false));
    body.setTextIsSelectable(true);
    card.addView(body,new LinearLayout.LayoutParams(-1,-2));
    wrap.addView(card,new LinearLayout.LayoutParams(-1,-2));
    ScrollView scroll=new ScrollView(a);NativeControls.prepare(scroll);scroll.addView(wrap);
    return AppAppearance.dialog(a).setTitle(title).setView(scroll).setPositiveButton("知道了",null).show();
  }
  static final class Stars extends Drawable {
    static final List<java.lang.ref.WeakReference<Stars>> instances=new ArrayList<>();
    static final Handler main=new Handler(Looper.getMainLooper());
    final Paint p=new Paint(3);final float[] xs=new float[100],ys=new float[100];
    static volatile boolean configured;
    boolean enabled;LinearGradient gradient;
    Stars(Context c){
      // Settings and geometry are prepared outside draw; even a plain background
      // must not wait for a SQLite reader while handling a frame.
      enabled=configured;
      Random random=new Random(87);for(int i=0;i<xs.length;i++){xs[i]=random.nextFloat();ys[i]=random.nextFloat();}
      synchronized(instances){instances.removeIf(ref->ref.get()==null);instances.add(new java.lang.ref.WeakReference<>(this));}
    }
    static void refresh(Context c){setting(AppSettings.bool(c,"starBackground",false));}
    static void setting(boolean value){
      if(Looper.myLooper()!=Looper.getMainLooper()){main.post(()->setting(value));return;}
      configured=value;
      synchronized(instances){instances.removeIf(ref->ref.get()==null);for(java.lang.ref.WeakReference<Stars> ref:instances){Stars stars=ref.get();if(stars!=null&&stars.enabled!=value){stars.enabled=value;stars.invalidateSelf();}}}
    }
    @Override protected void onBoundsChange(Rect b){gradient=new LinearGradient(0,0,b.width(),b.height()/2f,new int[]{0x180453a2,0x000453a2},null,Shader.TileMode.CLAMP);}
    public void draw(Canvas canvas){
      UiPerfStats.starDraw();canvas.drawColor(BG);if(!enabled)return;
      Rect b=getBounds();for(int i=0;i<xs.length;i++){p.setColor(i%4==0?0x552a78c7:0x222598dc);canvas.drawCircle(xs[i]*b.width(),ys[i]*b.height(),i%9==0?1.6f:.7f,p);}
      p.setShader(gradient);canvas.drawRect(b,p);p.setShader(null);
    }
    public void setAlpha(int a){}public void setColorFilter(ColorFilter f){}public int getOpacity(){return PixelFormat.OPAQUE;}
  }
}
