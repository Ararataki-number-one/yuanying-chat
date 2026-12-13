package local.pocketchat;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.cefrium.CefriumBrowser;
import com.cefrium.CefriumJsDialogType;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/** Native bottom sheets and modals owned by BrowserActivity (tabs, zoom, menu, library, permissions, engine info). */
final class BrowserSheetsUi {
  private BrowserSheetsUi(){}

  static void showJsDialog(BrowserActivity a,CefriumJsDialogType type,String text,String defaultPrompt,CefriumBrowser.JsDialogCallback callback){
    String title=type==CefriumJsDialogType.PROMPT?"网页输入提示":type==CefriumJsDialogType.CONFIRM?"网页确认":"网页提示";
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,title).hideClose();
    if(text!=null&&!text.isEmpty())d.note(text);
    final EditText input=type==CefriumJsDialogType.PROMPT?ReferenceUi.modalInput(d.body,"输入内容",defaultPrompt==null?"":defaultPrompt,""):null;
    final boolean[] answered={false};
    d.setOnDismissListener(ignored->{if(!answered[0]){answered[0]=true;callback.continueDialog(false,"");}});
    if(type==CefriumJsDialogType.ALERT){
      d.buttons("",()->{},"知道了",()->{if(!answered[0]){answered[0]=true;callback.continueDialog(true,"");}d.dismiss();});
    }else{
      d.buttons("取消",()->{if(!answered[0]){answered[0]=true;callback.continueDialog(false,"");}d.dismiss();},
          "确定",()->{if(!answered[0]){answered[0]=true;callback.continueDialog(true,input==null?"":input.getText().toString());}d.dismiss();});
    }
    d.show();
  }

  private static String tabHost(String url){
    if(url==null||url.isEmpty())return "新标签页";
    try{
      String host=Uri.parse(url).getHost();
      if(host!=null&&!host.isEmpty())return host.startsWith("www.")?host.substring(4):host;
    }catch(RuntimeException ignored){}
    String clean=url.replaceFirst("(?i)^https?://","");
    int slash=clean.indexOf('/');
    return slash>0?clean.substring(0,slash):clean;
  }

  static void showTabs(BrowserActivity a){
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(a,"网页窗口").asSheet();
    LinearLayout capHost=DesignUi.column(a);
    dialog.body.addView(capHost,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout barHost=DesignUi.column(a);
    dialog.body.addView(barHost,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout gridHost=DesignUi.column(a);
    dialog.body.addView(gridHost,new LinearLayout.LayoutParams(-1,-2));

    final boolean[] batchMode={false};
    final java.util.Set<BrowserActivity.Tab> picked=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    final java.util.Map<BrowserActivity.Tab,ImageView> thumbViews=new java.util.IdentityHashMap<>();
    final java.util.Map<BrowserActivity.Tab,View> placeholderViews=new java.util.IdentityHashMap<>();
    final BrowserActivity.Tab[] lastCapturedActive={null};

    final java.util.function.Consumer<BrowserActivity.Tab> applyThumb=target->{
      if(!dialog.isShowing()||a.destroyed||target==null)return;
      ImageView tv=thumbViews.get(target);
      if(tv==null)return;
      Bitmap bm=target.thumbnail;
      if(bm!=null&&!bm.isRecycled()){
        boolean wasHidden=tv.getVisibility()!=View.VISIBLE;
        tv.setImageBitmap(bm);
        tv.setVisibility(View.VISIBLE);
        if(wasHidden&&ReferenceUi.animationsEnabled()){
          tv.setAlpha(0f);
          tv.animate().alpha(1f).setDuration(170).setInterpolator(ReferenceUi.DAMPED).start();
        }else{
          tv.setAlpha(1f);
        }
        View ph=placeholderViews.get(target);
        if(ph!=null)ph.setVisibility(View.GONE);
      }
    };

    final Runnable[] refreshPreviewsRef={null};
    refreshPreviewsRef[0]=()->{
      if(!dialog.isShowing()||a.destroyed)return;
      BrowserActivity.Tab current=a.selected;
      List<BrowserActivity.Tab> snapshot=new ArrayList<>(a.tabs);
      for(BrowserActivity.Tab tab:snapshot){
        if(tab==current){
          if((tab.thumbnail==null||tab.thumbnail.isRecycled())&&a.tabController!=null){
            a.tabController.loadCachedThumbnailAsync(tab,()->applyThumb.accept(tab));
          }
          if(lastCapturedActive[0]!=current||tab.thumbnail==null||tab.thumbnail.isRecycled()){
            lastCapturedActive[0]=current;
            a.captureTabThumbnail(tab,true,()->applyThumb.accept(tab));
          }
        }else if(tab.thumbnail==null||tab.thumbnail.isRecycled()){
          if(a.tabController!=null){
            a.tabController.loadCachedThumbnailAsync(tab,()->{
              applyThumb.accept(tab);
              if(!dialog.isShowing()||a.destroyed)return;
              if((tab.thumbnail==null||tab.thumbnail.isRecycled())&&tab.web!=null&&!tab.web.isClosed()){
                a.captureTabThumbnail(tab,false,()->applyThumb.accept(tab));
              }
            });
          }else if(tab.web!=null&&!tab.web.isClosed()){
            a.captureTabThumbnail(tab,false,()->applyThumb.accept(tab));
          }
        }
      }
    };

    final java.util.function.Consumer<Boolean>[] renderRef=new java.util.function.Consumer[1];
    renderRef[0]=animateGrid->{
      if(a.destroyed)return;
      List<BrowserActivity.Tab> currentTabs=new ArrayList<>(a.tabs);
      picked.retainAll(currentTabs);
      if(currentTabs.size()<2&&batchMode[0]){
        batchMode[0]=false;
        picked.clear();
      }

      capHost.removeAllViews();
      LinearLayout cap=ReferenceUi.capacityBar(a,Profiles.display(a,Profiles.slot(a))+" · 标签容量",currentTabs.size(),BrowserActivity.MAX_TABS);
      LinearLayout.LayoutParams capLp=new LinearLayout.LayoutParams(-1,-2);
      capLp.bottomMargin=a.dp(currentTabs.size()>=2?6:10);
      capHost.addView(cap,capLp);

      barHost.removeAllViews();
      if(currentTabs.size()>=2){
        LinearLayout bar=DesignUi.row(a);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(a.dp(2),0,a.dp(2),a.dp(8));
        if(batchMode[0]){
          TextView selCount=ReferenceUi.tabular(ReferenceUi.crisp(ReferenceUi.workspaceText(a,
              "已选 "+picked.size()+" / "+currentTabs.size(),13,
              picked.isEmpty()?ReferenceUi.secondaryInk():ReferenceUi.brandBlue(),true)));
          selCount.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
          bar.addView(selCount,new LinearLayout.LayoutParams(0,-2,1));

          boolean allPicked=!currentTabs.isEmpty()&&picked.size()==currentTabs.size();
          Button selectAllBtn=ReferenceUi.link(a,allPicked?"取消全选":"全选",()->{
            ReferenceUi.hapticTick(dialog.root);
            if(allPicked)picked.clear();
            else picked.addAll(currentTabs);
            renderRef[0].accept(false);
          });
          selectAllBtn.setTextSize(13f);
          selectAllBtn.setMinHeight(a.dp(36));selectAllBtn.setMinimumHeight(a.dp(36));
          selectAllBtn.setPadding(a.dp(10),0,a.dp(10),0);
          bar.addView(selectAllBtn,new LinearLayout.LayoutParams(-2,-2));

          Button doneBtn=ReferenceUi.link(a,"完成",()->{
            ReferenceUi.hapticTick(dialog.root);
            batchMode[0]=false;picked.clear();
            renderRef[0].accept(false);
          });
          doneBtn.setTextSize(13f);
          doneBtn.setTextColor(ReferenceUi.secondaryInk());
          doneBtn.setMinHeight(a.dp(36));doneBtn.setMinimumHeight(a.dp(36));
          doneBtn.setPadding(a.dp(8),0,a.dp(2),0);
          bar.addView(doneBtn,new LinearLayout.LayoutParams(-2,-2));
        }else{
          Button batchBtn=ReferenceUi.link(a,"批量删除",()->{
            ReferenceUi.hapticTick(dialog.root);
            batchMode[0]=true;picked.clear();
            renderRef[0].accept(false);
          });
          batchBtn.setTextSize(12.5f);
          batchBtn.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
          batchBtn.setTextColor(ReferenceUi.brandBlue());
          batchBtn.setMinHeight(a.dp(34));batchBtn.setMinimumHeight(a.dp(34));
          batchBtn.setPadding(a.dp(11),0,a.dp(11),0);
          batchBtn.setBackground(new ReferenceSurfaces.AdaptiveSurface(a,999,0xffeef4ff,0xff1b2638,0x240067d8,0x366da4ff));
          ReferenceUi.attachPressScale(batchBtn,0.95f);
          bar.addView(batchBtn,new LinearLayout.LayoutParams(-2,a.dp(34)));

          bar.addView(new View(a),new LinearLayout.LayoutParams(0,1,1));

          Button closeOthersBtn=ReferenceUi.link(a,"关闭其他",()->{
            List<BrowserActivity.Tab> others=new ArrayList<>();
            for(BrowserActivity.Tab t:a.tabs)if(t!=a.selected)others.add(t);
            if(others.isEmpty())return;
            ReferenceUi.hapticTick(dialog.root);
            int closed=a.closeTabs(others);
            renderRef[0].accept(false);
            if(closed>0)a.showGestureHud("已关闭 "+closed+" 个其他标签页");
          });
          closeOthersBtn.setTextSize(12.5f);
          closeOthersBtn.setTextColor(ReferenceUi.redInk());
          closeOthersBtn.setMinHeight(a.dp(34));closeOthersBtn.setMinimumHeight(a.dp(34));
          closeOthersBtn.setPadding(a.dp(10),0,a.dp(4),0);
          bar.addView(closeOthersBtn,new LinearLayout.LayoutParams(-2,a.dp(34)));
        }
        barHost.addView(bar,new LinearLayout.LayoutParams(-1,-2));
      }

      thumbViews.clear();
      placeholderViews.clear();
      gridHost.removeAllViews();

      boolean canAdd=!batchMode[0]&&currentTabs.size()<BrowserActivity.MAX_TABS;
      boolean showAddTile=canAdd&&(currentTabs.size()%2==1);
      int totalCells=currentTabs.size()+(showAddTile?1:0);
      int gap=a.dp(10);

      LinearLayout grid=DesignUi.column(a);
      for(int i=0;i<totalCells;i+=2){
        LinearLayout row=DesignUi.row(a);
        row.setClipChildren(false);row.setClipToPadding(false);
        LinearLayout.LayoutParams rowLp=new LinearLayout.LayoutParams(-1,-2);
        if(i>0)rowLp.topMargin=gap;
        for(int col=0;col<2;col++){
          int idx=i+col;
          LinearLayout.LayoutParams cellLp=new LinearLayout.LayoutParams(0,-1,1);
          if(col==1)cellLp.setMarginStart(gap);
          if(idx<currentTabs.size()){
            BrowserActivity.Tab tab=currentTabs.get(idx);
            boolean active=tab==a.selected;
            boolean checked=batchMode[0]&&picked.contains(tab);
            ImageView[] tOut={null};
            View[] pOut={null};
            View card=buildTabPreviewCard(a,dialog,tab,active,batchMode[0],checked,
                ()->{
                  ReferenceUi.hapticTick(dialog.root);
                  a.closeTab(tab);
                  renderRef[0].accept(false);
                },
                ()->{
                  ReferenceUi.hapticTick(dialog.root);
                  if(picked.contains(tab))picked.remove(tab);
                  else picked.add(tab);
                  renderRef[0].accept(false);
                },
                ()->{
                  if(a.tabs.size()<2)return;
                  ReferenceUi.hapticTick(dialog.root);
                  batchMode[0]=true;
                  picked.clear();
                  picked.add(tab);
                  renderRef[0].accept(false);
                },
                tOut,pOut);
            if(tOut[0]!=null)thumbViews.put(tab,tOut[0]);
            if(pOut[0]!=null)placeholderViews.put(tab,pOut[0]);
            row.addView(card,cellLp);
          }else if(showAddTile&&idx==currentTabs.size()){
            View addCard=buildAddTabCard(a,()->{dialog.dismiss();a.newTab(BrowserPreferences.home(a));a.focusAddress();});
            row.addView(addCard,cellLp);
          }else{
            row.addView(new View(a),cellLp);
          }
        }
        grid.addView(row,rowLp);
      }
      gridHost.addView(grid,new LinearLayout.LayoutParams(-1,-2));

      if(batchMode[0]){
        int count=picked.size();
        String delLabel=count>0?("删除所选 ("+count+")"):"删除所选";
        dialog.buttons("取消",()->{
          batchMode[0]=false;picked.clear();
          renderRef[0].accept(false);
        },delLabel,()->{
          if(picked.isEmpty())return;
          int closed=a.closeTabs(new ArrayList<>(picked));
          picked.clear();
          batchMode[0]=false;
          renderRef[0].accept(false);
          if(closed>0)a.showGestureHud("已关闭 "+closed+" 个标签页");
        });
        Button delBtn=dialog.primary();
        if(delBtn!=null){
          delBtn.setEnabled(count>0);
          delBtn.setAlpha(count>0?1f:0.45f);
        }
      }else if(canAdd&&!showAddTile){
        dialog.buttons("",()->{},"新建标签页",()->{dialog.dismiss();a.newTab(BrowserPreferences.home(a));a.focusAddress();});
      }else if(!canAdd){
        dialog.buttons("关闭",dialog::dismiss,"",()->{});
      }else{
        dialog.buttons("",()->{},"",()->{});
      }

      if(dialog.isShowing()){
        dialog.resize();
        refreshPreviewsRef[0].run();
      }
      if(animateGrid)ReferenceUi.staggerReveal(grid,32,160);
    };

    renderRef[0].accept(false);
    dialog.show();
    ReferenceUi.staggerReveal(gridHost,32,160);
    refreshPreviewsRef[0].run();
  }

  private static View buildAddTabCard(BrowserActivity a,Runnable onAdd){
    LinearLayout card=DesignUi.column(a);
    card.setGravity(Gravity.CENTER);
    card.setPadding(a.dp(12),a.dp(18),a.dp(12),a.dp(18));
    card.setBackground(new RippleDrawable(
        ColorStateList.valueOf(ReferenceUi.tone(0x140067d8,0x246da4ff)),
        new ReferenceSurfaces.DashedGlassDrawable(a,16f),
        new ReferenceSurfaces.AdaptiveSurface(a,16,Color.WHITE,Color.WHITE)));
    ImageView plus=new ImageView(a);
    plus.setImageDrawable(new ReferenceSurfaces.IconTileDrawable(a,"plus",40,false,false));
    plus.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    card.addView(plus,new LinearLayout.LayoutParams(a.dp(40),a.dp(40)));
    TextView lbl=ReferenceUi.crisp(ReferenceUi.workspaceText(a,"新建标签页",13,ReferenceUi.inkPrimary(),true));
    lbl.setTypeface(ReferenceUi.TYPE_SEMIBOLD);lbl.setGravity(Gravity.CENTER);
    LinearLayout.LayoutParams llp=new LinearLayout.LayoutParams(-2,-2);llp.topMargin=a.dp(10);
    card.addView(lbl,llp);
    TextView hint=ReferenceUi.crisp(ReferenceUi.workspaceText(a,"打开新网页窗口",11,ReferenceUi.secondaryInk(),false));
    hint.setGravity(Gravity.CENTER);
    LinearLayout.LayoutParams hlp=new LinearLayout.LayoutParams(-2,-2);hlp.topMargin=a.dp(4);
    card.addView(hint,hlp);
    card.setClickable(true);card.setFocusable(true);
    card.setContentDescription("新建标签页");
    ReferenceUi.attachPressScale(card,0.965f);
    card.setOnClickListener(v->{ReferenceUi.hapticClick(v);onAdd.run();});
    return card;
  }

  private static View buildTabPreviewCard(BrowserActivity a,ReferenceUi.Modal dialog,BrowserActivity.Tab tab,boolean active,
      boolean batchMode,boolean checked,Runnable onCloseInPlace,Runnable onTogglePick,Runnable onLongEnterBatch,
      ImageView[] thumbOut,View[] placeholderOut){
    String host=tabHost(tab.url);
    String titleText=tab.title==null||tab.title.trim().isEmpty()?host:tab.title.trim();
    LinearLayout card=DesignUi.column(a);
    card.setPadding(a.dp(9),a.dp(9),a.dp(9),a.dp(9));
    boolean highlighted=batchMode?checked:active;
    android.graphics.drawable.Drawable bg=highlighted
        ?new ReferenceSurfaces.AdaptiveSurface(a,16,0xfff2f7ff,0xff162236,
            batchMode?0xa80067d8:0x7c0067d8,batchMode?0xb06da4ff:0x846da4ff,
            Math.max(1,Math.round(ReferenceUi.dpF(a,batchMode?1.4f:1.1f))))
        :new ReferenceSurfaces.CardSurfaceDrawable(a,16f);
    card.setBackground(new RippleDrawable(
        ColorStateList.valueOf(ReferenceUi.tone(0x140067d8,0x2682b3ff)),bg,
        new ReferenceSurfaces.AdaptiveSurface(a,16,Color.WHITE,Color.WHITE)));
    GlassMotion.press(card,false);

    LinearLayout head=DesignUi.row(a);
    head.setGravity(Gravity.CENTER_VERTICAL);
    head.setPadding(a.dp(2),0,0,a.dp(6));
    if(active){
      ImageView dot=new ImageView(a);
      dot.setImageDrawable(new ReferenceUi.HaloDotDrawable(a,ReferenceUi.brandAccent()));
      dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      LinearLayout.LayoutParams dlp=new LinearLayout.LayoutParams(a.dp(8),a.dp(8));dlp.setMarginEnd(a.dp(6));
      head.addView(dot,dlp);
    }else{
      ImageView glyph=new ImageView(a);
      glyph.setImageDrawable(new Ui.Icon("browser",ReferenceUi.secondaryInk()));
      glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      LinearLayout.LayoutParams glp=new LinearLayout.LayoutParams(a.dp(14),a.dp(14));glp.setMarginEnd(a.dp(5));
      head.addView(glyph,glp);
    }
    TextView title=ReferenceUi.crisp(ReferenceUi.workspaceText(a,titleText,13,highlighted?ReferenceUi.brandBlue():ReferenceUi.inkPrimary(),true));
    title.setTypeface(highlighted?ReferenceUi.TYPE_SEMIBOLD:ReferenceUi.TYPE_MEDIUM);
    title.setMaxLines(1);title.setEllipsize(TextUtils.TruncateAt.END);
    head.addView(title,new LinearLayout.LayoutParams(0,-2,1));

    if(batchMode){
      FrameLayout checkWrap=new FrameLayout(a);
      checkWrap.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      int badgeSz=a.dp(24);
      FrameLayout badge=new FrameLayout(a);
      badge.setBackground(checked
          ?new ReferenceSurfaces.AdaptiveSurface(a,999,ReferenceUi.brandAccent(),ReferenceUi.brandAccent())
          :new ReferenceSurfaces.AdaptiveSurface(a,999,0x00000000,0x00000000,0x44111827,0x55ffffff,Math.max(1,Math.round(ReferenceUi.dpF(a,1.4f)))));
      if(checked){
        ImageView tick=new ImageView(a);
        tick.setImageDrawable(new Ui.Icon("check",Color.WHITE));
        int tickSz=a.dp(14);
        badge.addView(tick,new FrameLayout.LayoutParams(tickSz,tickSz,Gravity.CENTER));
      }
      checkWrap.addView(badge,new FrameLayout.LayoutParams(badgeSz,badgeSz,Gravity.CENTER));
      LinearLayout.LayoutParams cLp=new LinearLayout.LayoutParams(a.dp(32),a.dp(32));cLp.setMarginStart(a.dp(4));
      head.addView(checkWrap,cLp);
    }else{
      Button closeBtn=ReferenceUi.iconButton(a,"close","关闭标签页 "+tab.url,onCloseInPlace);
      int closeInset=a.dp(4);
      closeBtn.setBackground(new RippleDrawable(ColorStateList.valueOf(ReferenceUi.tone(0x14111827,0x24ffffff)),
          new InsetDrawable(new ReferenceUi.AdaptiveSurface(a,999,0x10111827,0x1affffff),closeInset,closeInset,closeInset,closeInset),
          new InsetDrawable(new ReferenceUi.AdaptiveSurface(a,999,Color.WHITE,Color.WHITE),closeInset,closeInset,closeInset,closeInset)));
      LinearLayout.LayoutParams cLp=new LinearLayout.LayoutParams(a.dp(32),a.dp(32));cLp.setMarginStart(a.dp(4));
      head.addView(closeBtn,cLp);
    }
    card.addView(head,new LinearLayout.LayoutParams(-1,-2));

    FrameLayout preview=new FrameLayout(a);
    preview.setBackground(new ReferenceUi.AdaptiveSurface(a,10,0xfff2f4f8,0xff12151c,0x12111827,0x18ffffff,Math.max(1,a.dp(1))));
    final float previewRadius=a.dp(10);
    preview.setClipToOutline(true);
    preview.setOutlineProvider(new ViewOutlineProvider(){
      @Override public void getOutline(View v,Outline outline){outline.setRoundRect(0,0,v.getWidth(),v.getHeight(),previewRadius);}
    });

    Bitmap cached=tab.thumbnail;
    boolean hasBitmap=cached!=null&&!cached.isRecycled();
    ImageView thumb=new ImageView(a);
    thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
    thumb.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    if(hasBitmap){thumb.setImageBitmap(cached);thumb.setVisibility(View.VISIBLE);}
    else thumb.setVisibility(View.GONE);
    preview.addView(thumb,new FrameLayout.LayoutParams(-1,-1));

    LinearLayout placeholder=DesignUi.column(a);
    placeholder.setGravity(Gravity.CENTER);
    placeholder.setPadding(a.dp(8),a.dp(8),a.dp(8),a.dp(8));
    ImageView phIcon=new ImageView(a);
    phIcon.setImageDrawable(new ReferenceUi.IconTileDrawable(a,"browser",36,false,active));
    phIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    placeholder.addView(phIcon,new LinearLayout.LayoutParams(a.dp(36),a.dp(36)));
    placeholder.setVisibility(hasBitmap?View.GONE:View.VISIBLE);
    preview.addView(placeholder,new FrameLayout.LayoutParams(-1,-1));

    View previewRim=new View(a);
    previewRim.setBackground(new ReferenceUi.AdaptiveSurface(a,10,0x00000000,0x00000000,0x1e111827,0x24ffffff,Math.max(1,Math.round(ReferenceUi.dpF(a,0.75f)))));
    previewRim.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    preview.addView(previewRim,new FrameLayout.LayoutParams(-1,-1));

    if(thumbOut!=null)thumbOut[0]=thumb;
    if(placeholderOut!=null)placeholderOut[0]=placeholder;
    card.addView(preview,new LinearLayout.LayoutParams(-1,a.dp(124)));

    TextView hostLine=ReferenceUi.tabular(ReferenceUi.workspaceText(a,host,11,ReferenceUi.secondaryInk(),false));
    hostLine.setMaxLines(1);hostLine.setEllipsize(TextUtils.TruncateAt.END);
    hostLine.setPadding(a.dp(2),a.dp(6),a.dp(2),0);
    card.addView(hostLine,new LinearLayout.LayoutParams(-1,-2));

    card.setClickable(true);card.setFocusable(true);card.setSelected(highlighted);
    card.setContentDescription(batchMode
        ?((checked?"已选中标签页：":"选择标签页：")+titleText+"，"+host)
        :((active?"当前标签页：":"切换标签页：")+titleText+"，"+host));
    ReferenceUi.attachPressScale(card,0.965f);
    if(batchMode){
      card.setOnClickListener(v->onTogglePick.run());
    }else{
      card.setOnClickListener(v->{ReferenceUi.hapticClick(v);dialog.dismiss();if(a.tabs.contains(tab))a.select(tab);});
      card.setOnLongClickListener(v->{onLongEnterBatch.run();return true;});
    }
    return card;
  }

  static ReferenceUi.Modal showZoomSheet(BrowserActivity a,ReferenceUi.Modal previous,Runnable onDismissed){
    if(a.destroyed||a.isFinishing())return null;
    if(previous!=null&&previous.isShowing())previous.dismiss();
    boolean desktop=a.selected==null||a.selected.desktop;
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"网页缩放")
        .subtitle(Profiles.display(a,Profiles.slot(a))+" · "+BrowserDisplay.label(desktop)+" · 调整后立即生效")
        .asSheet();
    d.setOnDismissListener(ignored->onDismissed.run());

    LinearLayout card=ReferenceUi.modalGroup(a);
    card.setPadding(a.dp(14),a.dp(14),a.dp(14),a.dp(14));
    LinearLayout stepper=DesignUi.row(a);
    stepper.setGravity(Gravity.CENTER_VERTICAL);
    TextView amount=ReferenceUi.tabular(ReferenceUi.text(a,"",24,ReferenceUi.inkPrimary(),true));
    amount.setGravity(Gravity.CENTER);
    final Button[] minusRef={null},plusRef={null};
    final float[] presets={0.75f,1.00f,1.25f,1.50f,1.75f,2.00f};
    final Button[] presetBtns=new Button[presets.length];
    final int[] lastActivePreset={-1};
    Runnable refresh=()->{
      int pct=a.zoomPercent();
      float curZoom=a.viewport.pageZoom;
      String nextTxt=pct+"%";
      boolean hadValue=amount.getText()!=null&&amount.getText().length()>0;
      boolean changed=hadValue&&!nextTxt.contentEquals(amount.getText());
      amount.setText(nextTxt);
      if(changed&&ReferenceUi.animationsEnabled()){
        amount.animate().cancel();
        amount.setScaleX(1.09f);amount.setScaleY(1.09f);
        amount.animate().scaleX(1f).scaleY(1f).setDuration(210).setInterpolator(ReferenceUi.SPRING_BOUNCE).start();
      }
      if(minusRef[0]!=null){boolean ok=curZoom>BrowserPreferences.ZOOM_MIN+0.001f;minusRef[0].setEnabled(ok);minusRef[0].setAlpha(ok?1f:.38f);}
      if(plusRef[0]!=null){boolean ok=curZoom<BrowserPreferences.ZOOM_MAX-0.001f;plusRef[0].setEnabled(ok);plusRef[0].setAlpha(ok?1f:.38f);}
      int nextActive=-1;
      for(int i=0;i<presets.length;i++){
        Button pb=presetBtns[i];if(pb==null)continue;
        boolean active=Math.abs(curZoom-presets[i])<0.025f;
        if(active)nextActive=i;
        pb.setTextColor(active?ReferenceUi.primaryOnSolid():ReferenceUi.inkPrimary());
        pb.setTypeface(active?ReferenceUi.TYPE_SEMIBOLD:ReferenceUi.TYPE_MEDIUM);
        pb.setSelected(active);
        ReferenceUi.AdaptiveSurface face=active
            ?new ReferenceUi.AdaptiveSurface(a,12,0xff16171a,0xfff6f7f9)
            :new ReferenceUi.AdaptiveSurface(a,12,0xfff3f4f8,0xff1e222c,0x12111827,0x1affffff);
        pb.setBackground(new RippleDrawable(
            ColorStateList.valueOf(active?ReferenceUi.tone(0x24ffffff,0x1c111827):ReferenceUi.tone(0x160067d8,0x2882b3ff)),
            face,new ReferenceUi.AdaptiveSurface(a,12,Color.WHITE,Color.WHITE)));
        if(active&&hadValue&&lastActivePreset[0]!=i&&ReferenceUi.animationsEnabled()){
          pb.animate().cancel();
          pb.setScaleX(0.94f);pb.setScaleY(0.94f);
          pb.animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(ReferenceUi.SPRING_BOUNCE).start();
        }
      }
      lastActivePreset[0]=nextActive;
    };
    Button minus=DesignUi.button(a,"−",false,()->{ReferenceUi.hapticTick(d.root);a.setPageZoom(a.viewport.pageZoom-0.10f);refresh.run();});
    ReferenceUi.stylePill(minus,false,false);
    minus.setTextSize(20);minus.setPadding(0,0,0,0);minus.setContentDescription("缩小网页");minusRef[0]=minus;
    stepper.addView(minus,new LinearLayout.LayoutParams(a.dp(56),a.dp(48)));
    stepper.addView(amount,new LinearLayout.LayoutParams(0,a.dp(48),1));
    Button plus=DesignUi.button(a,"+",false,()->{ReferenceUi.hapticTick(d.root);a.setPageZoom(a.viewport.pageZoom+0.10f);refresh.run();});
    ReferenceUi.stylePill(plus,false,false);
    plus.setTextSize(20);plus.setPadding(0,0,0,0);plus.setContentDescription("放大网页");plusRef[0]=plus;
    stepper.addView(plus,new LinearLayout.LayoutParams(a.dp(56),a.dp(48)));
    card.addView(stepper,new LinearLayout.LayoutParams(-1,-2));

    LinearLayout presetRow=DesignUi.row(a);
    presetRow.setPadding(0,a.dp(12),0,0);
    for(int i=0;i<presets.length;i++){
      final float val=presets[i];
      String lbl=Math.round(val*100)+"%";
      Button pb=DesignUi.button(a,lbl,false,()->{ReferenceUi.hapticClick(d.root);a.setPageZoom(val);refresh.run();});
      pb.setTextSize(12);pb.setMinHeight(a.dp(36));pb.setMinimumHeight(a.dp(36));
      pb.setPadding(a.dp(2),a.dp(4),a.dp(2),a.dp(4));
      ReferenceUi.tabular(ReferenceUi.crisp(pb));
      ReferenceUi.attachPressScale(pb,0.93f);
      presetBtns[i]=pb;
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,a.dp(36),1);
      if(i>0)lp.setMarginStart(a.dp(6));
      presetRow.addView(pb,lp);
    }
    card.addView(presetRow,new LinearLayout.LayoutParams(-1,-2));
    d.body.addView(card,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalFooterNote(d.body,"支持 50%–250% 缩放，自动记住当前环境设置且不重新加载网页；页面内仍可双指缩放。");
    d.buttons("恢复 100%",()->{ReferenceUi.hapticClick(d.root);a.setPageZoom(BrowserPreferences.ZOOM_DEFAULT);refresh.run();},"完成",d::dismiss);
    refresh.run();
    d.show();
    if(d.getWindow()!=null){
      d.getWindow().setDimAmount(AppAppearance.dark()?.20f:.08f);
      if(Build.VERSION.SDK_INT>=31){
        d.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
        d.getWindow().setBackgroundBlurRadius(0);
      }
    }
    return d;
  }

  static void showMenu(BrowserActivity a){
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(a,"浏览器菜单").asSheet();
    boolean desktop=a.selected!=null&&a.selected.desktop;
    int zoomPct=a.zoomPercent();
    int gap=a.dp(8);

    // Luminous environment identity header card
    LinearLayout envHeader=DesignUi.row(a);
    envHeader.setGravity(Gravity.CENTER_VERTICAL);
    envHeader.setBackground(new ReferenceSurfaces.CardSurfaceDrawable(a,16f));
    envHeader.setPadding(a.dp(12),a.dp(10),a.dp(12),a.dp(10));
    int slot=Profiles.slot(a);
    EnvironmentWorkspaceStyle.Emblem envEmblem=new EnvironmentWorkspaceStyle.Emblem(a,false);
    envEmblem.bind(slot);
    LinearLayout.LayoutParams emLp=new LinearLayout.LayoutParams(a.dp(40),a.dp(40));emLp.setMarginEnd(a.dp(12));
    envHeader.addView(envEmblem,emLp);
    LinearLayout envCopy=DesignUi.column(a);
    TextView envCaption=ReferenceUi.crisp(ReferenceUi.workspaceText(a,Profiles.display(a,slot),14,ReferenceUi.inkPrimary(),true));
    envCaption.setTypeface(ReferenceUi.TYPE_SEMIBOLD);ReferenceUi.single(envCaption);
    envCopy.addView(envCaption);
    String rawVer=CefriumEngine.chromiumVersion();
    String major=rawVer!=null&&rawVer.contains(".")?rawVer.substring(0,rawVer.indexOf('.')):"158";
    TextView envSub=ReferenceUi.tabular(ReferenceUi.crisp(ReferenceUi.workspaceText(a,"隔离槽 "+String.format(Locale.ROOT,"%02d",slot+1)+" · Chromium "+major,11,ReferenceUi.secondaryInk(),false)));
    envSub.setPadding(0,a.dp(2),0,0);ReferenceUi.single(envSub);
    envCopy.addView(envSub);
    envHeader.addView(envCopy,new LinearLayout.LayoutParams(0,-2,1));
    TextView modeTag=ReferenceUi.microTag(a,desktop?"电脑版":"手机版",desktop?2:0);
    envHeader.addView(modeTag,new LinearLayout.LayoutParams(-2,-2));
    if(zoomPct!=100){
      TextView zTag=ReferenceUi.microTag(a,zoomPct+"%",2);
      LinearLayout.LayoutParams zLp=new LinearLayout.LayoutParams(-2,-2);zLp.setMarginStart(a.dp(6));
      envHeader.addView(zTag,zLp);
    }
    LinearLayout.LayoutParams ehLp=new LinearLayout.LayoutParams(-1,-2);ehLp.bottomMargin=a.dp(12);
    dialog.body.addView(envHeader,ehLp);

    // 2x4 Horology Quick Action Grid for high-frequency actions (zero scrolling needed)
    LinearLayout quickGrid=DesignUi.column(a);
    quickGrid.setClipChildren(false);quickGrid.setClipToPadding(false);

    LinearLayout row1=DesignUi.row(a);row1.setClipChildren(false);row1.setClipToPadding(false);
    addMenuTile(a,row1,0,gap,"lock","密码本·2FA",false,()->{dialog.dismiss();a.showVaultSheet();});
    addMenuTile(a,row1,1,gap,"cookie","Cookie",false,()->{dialog.dismiss();a.showCookieSheet();});
    addMenuTile(a,row1,2,gap,"shield","DNS 检测",false,()->{dialog.dismiss();a.showDnsLeakSheet();});
    addMenuTile(a,row1,3,gap,desktop?"desktop":"phone",desktop?"电脑版":"手机版",desktop,()->{
      dialog.dismiss();
      if(a.selected!=null)a.requestFingerprintDesktop(!a.selected.desktop);
    });
    quickGrid.addView(row1,new LinearLayout.LayoutParams(-1,-2));

    LinearLayout row2=DesignUi.row(a);row2.setClipChildren(false);row2.setClipToPadding(false);
    addMenuTile(a,row2,0,gap,"zoom",zoomPct==100?"网页缩放":"缩放 "+zoomPct+"%",zoomPct!=100,()->{dialog.dismiss();a.showZoomSheet();});
    addMenuTile(a,row2,1,gap,"star","收藏夹",false,()->{dialog.dismiss();a.showLibrary("bookmarks","收藏夹");});
    addMenuTile(a,row2,2,gap,"book","浏览历史",false,()->{dialog.dismiss();a.showLibrary("history","浏览历史");});
    addMenuTile(a,row2,3,gap,"download","下载文件",false,()->{dialog.dismiss();a.files.showDownloads();});
    LinearLayout.LayoutParams r2Lp=new LinearLayout.LayoutParams(-1,-2);r2Lp.topMargin=gap;
    quickGrid.addView(row2,r2Lp);
    dialog.body.addView(quickGrid,new LinearLayout.LayoutParams(-1,-2));

    // Section 1: Environment & Privacy
    ReferenceUi.modalSection(dialog.body,"环境与隐私");
    LinearLayout envGroup=ReferenceUi.modalGroup(a);
    ReferenceUi.modalRowAction(envGroup,"scan","扫一扫（识别网址或 2FA）",false,()->{dialog.dismiss();a.openQrScanner();});
    ReferenceUi.modalRowAction(envGroup,"globe","此环境的网络设置",false,()->{dialog.dismiss();a.openNetworkSettings();});
    ReferenceUi.modalRowAction(envGroup,"shield","Chromium 指纹配置与当前网页自测",false,()->{dialog.dismiss();a.showFingerprintSettings();});
    String langVal=a.currentLanguageLabel();
    boolean customLang=langVal!=null&&!langVal.startsWith("跟随应用")&&!langVal.startsWith("跟随出口")&&!langVal.startsWith("跟随手机")&&!langVal.startsWith("跟随系统");
    ReferenceUi.modalSelectorRow(envGroup,"language","网页语言",langVal,customLang,()->{dialog.dismiss();a.showLanguageSheet();});
    String adLabel=a.currentAdBlockMenuLabel();
    String adVal=adLabel.contains(" · ")?adLabel.substring(adLabel.indexOf(" · ")+3):adLabel;
    ReferenceUi.modalSelectorRow(envGroup,"filter","广告与追踪拦截",adVal,a.adBlockEnabled,()->{dialog.dismiss();a.showAdBlockSheet();});
    String homeUrl=BrowserPreferences.home(a);
    BrowserHomePresets.Preset homePreset=BrowserHomePresets.match(homeUrl);
    String homeLabel=BrowserPreferences.homeLabel(a);
    ReferenceUi.modalSelectorRow(envGroup,homePreset!=null?homePreset.glyph:"home",BrowserSettingsUi.TITLE,homeLabel,false,()->{dialog.dismiss();BrowserSettingsUi.show(a,a::onHomePreferenceChanged);});
    dialog.body.addView(envGroup,new LinearLayout.LayoutParams(-1,-2));

    // Section 2: Migration & Workspace
    ReferenceUi.modalSection(dialog.body,"迁移与工作区");
    LinearLayout wsGroup=ReferenceUi.modalGroup(a);
    ReferenceUi.modalRowAction(wsGroup,"backup","打包迁移此环境 (.pcenv)",false,()->{dialog.dismiss();a.showBundleExport();});
    ReferenceUi.modalRowAction(wsGroup,"shortcut","添加到手机桌面快捷方式",false,()->{dialog.dismiss();a.pinCurrentEnvironmentShortcut();});
    ReferenceUi.modalRowAction(wsGroup,"window","环境管理",false,()->{dialog.dismiss();a.showEnvironments();});
    ReferenceUi.modalRowAction(wsGroup,"download","下载中心",false,()->{
      dialog.dismiss();
      try{a.startActivity(new Intent(a,DownloadCenterActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));}
      catch(RuntimeException ignored){}
    });
    dialog.body.addView(wsGroup,new LinearLayout.LayoutParams(-1,-2));

    // Section 3: App & System
    ReferenceUi.modalSection(dialog.body,"系统与内核");
    LinearLayout sysGroup=ReferenceUi.modalGroup(a);
    ReferenceUi.modalRowAction(sysGroup,"settings","应用设置",false,()->{dialog.dismiss();a.openWorkspace("settings");});
    ReferenceUi.modalRowAction(sysGroup,"cpu","内核信息",false,()->{dialog.dismiss();a.engineInfo();});
    ReferenceUi.modalRowAction(sysGroup,"browser","设为系统默认浏览器",false,()->{dialog.dismiss();a.defaultBrowser();});
    dialog.body.addView(sysGroup,new LinearLayout.LayoutParams(-1,-2));

    // Separated danger action card
    LinearLayout dangerGroup=ReferenceUi.modalActionCard(a);
    ReferenceUi.modalRowAction(dangerGroup,"close","关闭浏览器",true,()->{dialog.dismiss();a.confirmCloseBrowser();});
    LinearLayout.LayoutParams dgLp=new LinearLayout.LayoutParams(-1,-2);dgLp.topMargin=a.dp(12);
    dialog.body.addView(dangerGroup,dgLp);

    dialog.show();
    if(ReferenceUi.animationsEnabled()){
      envEmblem.setScaleX(0.86f);envEmblem.setScaleY(0.86f);
      envEmblem.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(ReferenceUi.SPRING_BOUNCE).start();
    }
    ReferenceUi.staggerReveal(row1,24,100);
    ReferenceUi.staggerReveal(row2,24,100);
  }

  private static void addMenuTile(BrowserActivity a,LinearLayout row,int col,int gap,String glyph,String label,boolean active,Runnable click){
    LinearLayout tile=ReferenceUi.quickActionTile(a,glyph,label,active,click);
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
    if(col>0)lp.setMarginStart(gap);
    row.addView(tile,lp);
  }

  static void showAdBlockSheet(BrowserActivity a){
    if(a.destroyed||a.isFinishing())return;
    final boolean[] draftEnabled={a.adBlockEnabled};
    final java.util.LinkedHashSet<String> draftWhitelist=new java.util.LinkedHashSet<>(a.adBlockWhitelist);
    final String currentHost=a.selected==null?"":BrowserTrackerBlocker.normalizeSiteHost(a.selected.url);
    final int blockedNow=a.selected==null?0:a.selected.blockedCount.get();

    ReferenceUi.Modal dialog=new ReferenceUi.Modal(a,"广告与追踪拦截").asSheet();
    LinearLayout body=dialog.body;

    final LinearLayout stripHost=DesignUi.column(a);
    LinearLayout.LayoutParams hostLp=new LinearLayout.LayoutParams(-1,-2);hostLp.bottomMargin=a.dp(4);
    body.addView(stripHost,hostLp);

    TextView envHint=ReferenceUi.workspaceText(a,
        "当前环境："+Profiles.display(a,Profiles.slot(a))+" · 各环境独立配置，默认关闭以兼顾风控脚本与登录兼容",
        ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false);
    envHint.setPadding(a.dp(4),a.dp(8),a.dp(4),a.dp(2));
    body.addView(envHint,new LinearLayout.LayoutParams(-1,-2));

    ReferenceUi.modalSection(body,"拦截模式（仅当前环境）");
    LinearLayout modeGroup=ReferenceUi.modalGroup(a);
    body.addView(modeGroup,new LinearLayout.LayoutParams(-1,-2));

    final LinearLayout siteSectionHost=DesignUi.column(a);
    body.addView(siteSectionHost,new LinearLayout.LayoutParams(-1,-2));

    final LinearLayout listSectionHost=DesignUi.column(a);
    body.addView(listSectionHost,new LinearLayout.LayoutParams(-1,-2));

    final Runnable[] renderRef={null};
    Runnable render=()->{
      boolean siteAllowed=!currentHost.isEmpty()&&BrowserTrackerBlocker.isWhitelisted(currentHost,draftWhitelist);
      String statusVal=!draftEnabled[0]?"已关闭":(siteAllowed?"此站已放行":"已开启");

      stripHost.removeAllViews();
      LinearLayout strip=ReferenceUi.specStrip(a,new String[][]{
          {"当前状态",statusVal},
          {"本页已拦截",blockedNow+" 项"},
          {"内置规则",BrowserTrackerBlocker.ruleCount()+" 域名"}
      });
      strip.setBackground(new ReferenceUi.CardSurfaceDrawable(a,16f));
      stripHost.addView(strip,new LinearLayout.LayoutParams(-1,-2));

      modeGroup.removeAllViews();
      ReferenceUi.modalChoice(modeGroup,"关闭拦截（默认 · 最高兼容）",
          "保留所有脚本与请求，不改变网页风控与第三方登录行为",!draftEnabled[0],()->{
            draftEnabled[0]=false;
            if(renderRef[0]!=null)renderRef[0].run();
          });
      ReferenceUi.modalChoice(modeGroup,"开启轻量广告与追踪拦截",
          "在网络层静默阻断常见第三方广告、埋点与录屏脚本，绝不拦截主页面与第一方资源",draftEnabled[0],()->{
            draftEnabled[0]=true;
            if(renderRef[0]!=null)renderRef[0].run();
          });

      siteSectionHost.removeAllViews();
      if(!currentHost.isEmpty()){
        ReferenceUi.modalSection(siteSectionHost,"当前网站放行白名单");
        LinearLayout siteGroup=ReferenceUi.modalGroup(a);
        boolean exactPresent=draftWhitelist.contains(currentHost);
        boolean effectiveAllowed=BrowserTrackerBlocker.isWhitelisted(currentHost,draftWhitelist);
        String detail=effectiveAllowed
            ?"已放行，此站点及子域名不会拦截任何请求（再次点击可取消放行）"
            :"如遇登录异常、验证码失败或资源缺失，可点此一键放行当前站点";
        ReferenceUi.modalChoice(siteGroup,"放行当前站点 · "+currentHost,detail,effectiveAllowed,()->{
          if(exactPresent){
            draftWhitelist.remove(currentHost);
          }else if(effectiveAllowed){
            // Remove any matching parent suffix so the user can re-enable blocking cleanly.
            java.util.Iterator<String> it=draftWhitelist.iterator();
            while(it.hasNext()){
              String entry=it.next();
              if(currentHost.equals(entry)||currentHost.endsWith("."+entry))it.remove();
            }
          }else{
            draftWhitelist.add(currentHost);
          }
          if(renderRef[0]!=null)renderRef[0].run();
        });
        siteSectionHost.addView(siteGroup,new LinearLayout.LayoutParams(-1,-2));
      }

      listSectionHost.removeAllViews();
      if(!draftWhitelist.isEmpty()){
        ReferenceUi.modalSection(listSectionHost,"已放行站点（"+draftWhitelist.size()+"）");
        LinearLayout wlGroup=ReferenceUi.modalGroup(a);
        for(String host:new ArrayList<>(draftWhitelist)){
          final String targetHost=host;
          ReferenceUi.modalChoice(wlGroup,targetHost,"点击从此环境白名单中移除",true,()->{
            draftWhitelist.remove(targetHost);
            if(renderRef[0]!=null)renderRef[0].run();
          });
        }
        listSectionHost.addView(wlGroup,new LinearLayout.LayoutParams(-1,-2));
      }
      dialog.resize();
    };
    renderRef[0]=render;
    render.run();

    ReferenceUi.modalFooterNote(body,"采用纯本地 O(1) 域名哈希表过滤，无正则卡顿；保存后将刷新当前标签页使策略立即生效。");
    dialog.buttons("取消",dialog::dismiss,"保存并刷新",()->{
      dialog.dismiss();
      a.applyAdBlockSettings(draftEnabled[0],draftWhitelist);
    });
    dialog.show();
  }

  static void showOrientationSheet(BrowserActivity a){
    if(a.destroyed||a.isFinishing())return;
    String current=BrowserOrientationPolicy.normalize(a.orientationMode);
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(a,"屏幕方向与宽屏").asSheet();
    LinearLayout group=ReferenceUi.modalGroup(a);
    ReferenceUi.modalChoice(group,"自动旋转（默认）",
        "跟随系统自动旋转，横握手机、平板或折叠屏展开时自动切换宽屏布局，视频全屏自动横屏",
        BrowserOrientationPolicy.MODE_AUTO.equals(current),()->{
          dialog.dismiss();
          a.applyOrientationMode(BrowserOrientationPolicy.MODE_AUTO);
        });
    ReferenceUi.modalChoice(group,"锁定横屏",
        "始终以宽屏横屏显示，适合电脑版网页、宽表格与沉浸式阅读",
        BrowserOrientationPolicy.MODE_LANDSCAPE.equals(current),()->{
          dialog.dismiss();
          a.applyOrientationMode(BrowserOrientationPolicy.MODE_LANDSCAPE);
        });
    ReferenceUi.modalChoice(group,"锁定竖屏",
        "日常浏览固定竖屏；仅在网页视频进入全屏时自动切换横屏",
        BrowserOrientationPolicy.MODE_PORTRAIT.equals(current),()->{
          dialog.dismiss();
          a.applyOrientationMode(BrowserOrientationPolicy.MODE_PORTRAIT);
        });
    dialog.body.addView(group,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalFooterNote(dialog.body,"旋转或切换方向时不重载当前网页，电脑版视口与缩放自动平滑适配。");
    dialog.buttons("关闭",dialog::dismiss,"",()->{});
    dialog.show();
  }

  static void showLinkMenu(BrowserActivity a,String url){
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(a,"链接").asSheet();
    boolean secure=url!=null&&url.startsWith("https://"),plainHttp=url!=null&&url.startsWith("http://");
    LinearLayout urlCard=ReferenceUi.modalGroup(a);urlCard.setPadding(a.dp(14),a.dp(12),a.dp(14),a.dp(12));
    LinearLayout head=DesignUi.row(a);head.setGravity(Gravity.CENTER_VERTICAL);head.setPadding(a.dp(2),0,a.dp(2),a.dp(8));
    TextView cap=ReferenceUi.crisp(ReferenceUi.workspaceText(a,"目标链接",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),true));
    cap.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    head.addView(cap,new LinearLayout.LayoutParams(0,-2,1));
    if(secure||plainHttp)head.addView(ReferenceUi.microTag(a,secure?"HTTPS":"HTTP",secure?1:-1),new LinearLayout.LayoutParams(-2,-2));
    urlCard.addView(head,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout well=DesignUi.column(a);well.setBackground(new ReferenceUi.RecessedBoxDrawable(a,12f));
    well.setPadding(a.dp(12),a.dp(10),a.dp(12),a.dp(10));
    TextView link=ReferenceUi.mono(ReferenceUi.workspaceText(a,url,ReferenceUi.SECONDARY_SIZE,ReferenceUi.inkPrimary(),false));
    link.setMaxLines(3);link.setEllipsize(TextUtils.TruncateAt.END);link.setTextIsSelectable(true);
    well.addView(link,new LinearLayout.LayoutParams(-1,-2));
    urlCard.addView(well,new LinearLayout.LayoutParams(-1,-2));
    dialog.body.addView(urlCard,new LinearLayout.LayoutParams(-1,-2));
    a.action(dialog,"在新标签页打开",()->a.newTab(url));
    a.action(dialog,"在当前标签页打开",()->a.go(url));
    a.action(dialog,"复制链接",()->{
      ReferenceUi.hapticConfirm(dialog.root);
      try{
        ClipboardManager cm=(ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE);
        if(cm!=null){cm.setPrimaryClip(ClipData.newPlainText("链接",url));a.message("已复制链接");}
        else a.message("系统剪贴板暂不可用");
      }catch(RuntimeException ignored){a.message("系统剪贴板暂不可用");}
    });
    dialog.show();
  }

  static void showLibrary(BrowserActivity a,String key,String title){
    JSONArray rows=a.library.list(key);boolean history="history".equals(key);
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(a,title).asSheet();
    if(rows.length()==0){
      dialog.body.addView(ReferenceUi.modalEmpty(a,history?"book":"star","暂无记录",
          history?"访问网页后会按时间记录在此处。":"在网页工具中点击“收藏此页”即可添加到收藏夹。"),new LinearLayout.LayoutParams(-1,-2));
    }else{
      TextView count=ReferenceUi.tabular(ReferenceUi.workspaceText(a,rows.length()+(history?" 条浏览历史":" 条网页收藏"),ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));
      count.setPadding(0,0,0,a.dp(12));
      dialog.body.addView(count,new LinearLayout.LayoutParams(-1,-2));
      LinearLayout group=ReferenceUi.modalGroup(a);
      for(int i=0;i<rows.length();i++){
        if(i>0)group.addView(ReferenceUi.modalDivider(a,56));
        JSONObject row=rows.optJSONObject(i);String targetUrl=row.optString("url");
        LinearLayout item=DesignUi.row(a);item.setGravity(Gravity.CENTER_VERTICAL);
        item.setPadding(a.dp(16),a.dp(11),a.dp(14),a.dp(11));item.setMinimumHeight(a.dp(58));
        item.setBackground(new RippleDrawable(ColorStateList.valueOf(ReferenceUi.tone(0x140067d8,0x2682b3ff)),new ColorDrawable(Color.TRANSPARENT),new ColorDrawable(Color.WHITE)));
        ImageView icon=new ImageView(a);icon.setImageDrawable(new ReferenceUi.IconTileDrawable(a,history?"globe":"star",28,false,false));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(a.dp(28),a.dp(28));ip.setMarginEnd(a.dp(12));item.addView(icon,ip);
        LinearLayout copy=DesignUi.column(a);
        TextView name=ReferenceUi.crisp(ReferenceUi.workspaceText(a,row.optString("title"),15,ReferenceUi.inkPrimary(),true));
        name.setTypeface(ReferenceUi.TYPE_MEDIUM);name.setMaxLines(1);name.setEllipsize(TextUtils.TruncateAt.END);copy.addView(name);
        TextView urlText=ReferenceUi.tabular(ReferenceUi.workspaceText(a,targetUrl,ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));urlText.setMaxLines(1);urlText.setEllipsize(TextUtils.TruncateAt.END);urlText.setPadding(0,a.dp(3),0,0);copy.addView(urlText);
        item.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
        ImageView arrow=new ImageView(a);arrow.setImageDrawable(new Ui.Icon("chevron-right",ReferenceUi.chevronInk()));
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(a.dp(14),a.dp(14));ap.setMarginStart(a.dp(8));item.addView(arrow,ap);
        item.setClickable(true);item.setFocusable(true);
        item.setOnClickListener(v->{ReferenceUi.hapticClick(v);dialog.dismiss();a.go(targetUrl);});
        group.addView(item,new LinearLayout.LayoutParams(-1,-2));
      }
      dialog.body.addView(group,new LinearLayout.LayoutParams(-1,-2));
      if(history){
        LinearLayout clearCard=ReferenceUi.modalActionCard(a);
        ReferenceUi.modalRowAction(clearCard,"trash","清空浏览历史",true,()->{
          dialog.dismiss();
          ReferenceUi.Modal confirm=new ReferenceUi.Modal(a,"清空浏览历史？").hideClose();
          confirm.body.addView(ReferenceUi.modalImpactPair(a,"将清空全部浏览历史","此环境保存的访问网址记录将被永久清除。","网站登录状态会安全保留","已登录的网站会话、Cookie 与收藏夹不受影响。"),new LinearLayout.LayoutParams(-1,-2));
          confirm.buttons("取消",confirm::dismiss,"清空",()->{confirm.dismiss();a.library.clearHistory();});
          confirm.show();
        });
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.topMargin=a.dp(10);
        dialog.body.addView(clearCard,cp);
      }
    }
    dialog.buttons("关闭",dialog::dismiss,"",()->{});dialog.show();
  }

  static void showEngineInfo(BrowserActivity a){
    String fpShort=a.fp==null||a.fp.state==null?"待确认":"v"+a.fp.state.revision;
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"独立 Chromium 内核");
    LinearLayout spec=ReferenceUi.modalGroup(a);
    LinearLayout strip=ReferenceUi.specStrip(a,new String[][]{{"引擎","Blink / V8"},{"隔离","独立 Profile"},{"指纹版本",fpShort}});
    LinearLayout.LayoutParams stp=new LinearLayout.LayoutParams(-1,-2);stp.setMargins(a.dp(12),a.dp(12),a.dp(12),a.dp(2));
    spec.addView(strip,stp);
    ReferenceUi.modalFieldRow(spec,"内置内核",BrowserActivity.providerVersion(),true);
    d.body.addView(spec,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalSection(d.body,"说明与边界");
    LinearLayout notes=ReferenceUi.modalGroup(a);
    String[][] sections={
      {"browser","独立 Chromium 引擎","直接内置 Chromium "+CefriumEngine.chromiumVersion()+"（Cefrium "+CefriumEngine.sdkVersion()+"），不依赖手机系统 WebView。默认打开电脑版视口，支持原生双指缩放、顶部下拉刷新、底栏左右滑动秒切标签、横屏/折叠屏自适应与视频全屏自动横屏，并在同源切换时自动去重冗余视口同步。"},
      {"shield","指纹与自检边界","支持 Windows 11 / macOS / Linux 多平台桌面成套画像与原生 CDP 接管 UA、Client Hints、时区、多语言优先级（含 Accept-Language / Intl）与 CPU 核数，配合桌面屏幕尺寸与 pointer/hover 媒体查询对齐、WebGL/WebGPU 拟真与能力上限一致化、Canvas/measureText、Audio/Analyser、Element/Range ClientRects 稳定微扰、空白 iframe 防逃逸、同源/Blob Worker 线程指纹补注、桌面电源/外设隐身、WebRTC 防泄漏与 toString 伪装，并可在指纹设置中生成 16 项实时自检报告；TLS / HTTP2 复用内置原生 Chromium 协议栈，Service Worker、AudioWorklet 与系统字体枚举仍以原生边界为准。"},
      {"globe","网络与隔离范围","每个环境对应独立 CefriumProfile 数据目录与 Cookie，独立绑定应用内线路、HTTP/HTTPS/SOCKS5 代理或系统网络；支持按环境可选开启纯本地广告与追踪拦截及站点白名单；下载（含 Blob 文件）走内核原生网络栈，后台标签按需唤醒并自动 LRU 休眠释放内存。"},
      {"lock","权限与扩展限制","摄像头、麦克风和大致位置按网站逐次授权。Chrome 商店 .crx 扩展暂不支持。"}
    };
    for(String[] s:sections)ReferenceUi.modalTopicItem(notes,s[0],s[1],s[2]);
    d.body.addView(notes,new LinearLayout.LayoutParams(-1,-2));
    d.buttons("关闭",d::dismiss,"",()->{});d.show();
  }

  static void showSitePermissions(BrowserActivity a){
    BrowserActivity.Tab tab=a.selected;if(tab==null)return;
    CefriumBrowser view=tab.web;long navigation=tab.generation;
    boolean secure=tab.url!=null&&tab.url.startsWith("https://");
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"当前网站权限");
    LinearLayout siteCard=ReferenceUi.modalGroup(a);
    LinearLayout urlBlock=DesignUi.column(a);urlBlock.setTag("horology.spec");
    urlBlock.setPadding(a.dp(12),a.dp(12),a.dp(12),a.dp(4));
    LinearLayout urlHead=DesignUi.row(a);urlHead.setGravity(Gravity.CENTER_VERTICAL);urlHead.setPadding(a.dp(4),0,a.dp(4),a.dp(8));
    TextView urlKey=ReferenceUi.crisp(ReferenceUi.workspaceText(a,"当前网址",ReferenceUi.ACTION_SIZE,ReferenceUi.specKeyInk(),false));
    urlKey.setTypeface(ReferenceUi.TYPE_REGULAR);
    urlHead.addView(urlKey,new LinearLayout.LayoutParams(0,-2,1));
    urlHead.addView(ReferenceUi.microTag(a,secure?"HTTPS":"HTTP",secure?1:-1),new LinearLayout.LayoutParams(-2,-2));
    urlBlock.addView(urlHead,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout urlWell=DesignUi.column(a);urlWell.setBackground(new ReferenceUi.RecessedBoxDrawable(a,12f));
    urlWell.setPadding(a.dp(12),a.dp(9),a.dp(12),a.dp(9));
    TextView urlVal=ReferenceUi.mono(ReferenceUi.workspaceText(a,tab.url,ReferenceUi.SECONDARY_SIZE,ReferenceUi.inkPrimary(),false));
    urlVal.setTextIsSelectable(true);
    urlWell.addView(urlVal,new LinearLayout.LayoutParams(-1,-2));
    urlBlock.addView(urlWell,new LinearLayout.LayoutParams(-1,-2));
    siteCard.addView(urlBlock,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout posture=ReferenceUi.permissionPostureStrip(a,new String[][]{{"摄像头","按次确认"},{"麦克风","按次确认"},{"大致位置","按次确认"}});
    LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(-1,-2);pp.setMargins(a.dp(12),a.dp(4),a.dp(12),a.dp(2));
    siteCard.addView(posture,pp);
    LinearLayout policyRow=ReferenceUi.modalFieldRow(siteCard,"授权策略","摄像头、麦克风和大致位置在网站请求时逐次确认；系统授权不等于自动允许网站。",false);
    if(policyRow.getChildCount()>1&&policyRow.getChildAt(1) instanceof TextView){
      TextView pv=(TextView)policyRow.getChildAt(1);
      pv.setTextColor(ReferenceUi.secondaryInk());pv.setTypeface(ReferenceUi.TYPE_REGULAR);
      pv.setTextSize(TypedValue.COMPLEX_UNIT_SP,13f);ReferenceUi.prose(pv);
    }
    d.body.addView(siteCard,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout warn=ReferenceUi.modalWarning(a,"info","结束网页会丢失未提交输入","结束当前网页可停止此页已开始的媒体访问；未提交的网页输入可能丢失。");
    LinearLayout.LayoutParams wp=new LinearLayout.LayoutParams(-1,-2);wp.topMargin=a.dp(10);
    d.body.addView(warn,wp);
    d.buttons("返回",d::dismiss,"结束网页并重载",()->{
      d.dismiss();
      if(!a.pageNavigationCurrent(tab,view,tab,navigation)){a.message("网页已变化，请重新打开当前网站权限");return;}
      a.exitFullscreenMode();
      if(!a.pageNavigationCurrent(tab,view,tab,navigation))return;
      a.retire(tab);tab.savedNavigation=null;a.showSelected();a.updateChrome();
    });
    d.show();
  }

  static void showExternalLinkConfirm(BrowserActivity a,String url){
    Uri uri;try{uri=Uri.parse(url);}catch(RuntimeException invalid){return;}String scheme=uri.getScheme();
    if(!"mailto".equalsIgnoreCase(scheme)&&!"tel".equalsIgnoreCase(scheme)&&!"sms".equalsIgnoreCase(scheme)){a.message("已阻止此链接类型");return;}
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"打开外部应用？").hideClose();
    LinearLayout card=ReferenceUi.modalGroup(a);card.setPadding(a.dp(14),a.dp(12),a.dp(14),a.dp(12));
    LinearLayout head=DesignUi.row(a);head.setGravity(Gravity.CENTER_VERTICAL);head.setPadding(a.dp(2),0,a.dp(2),a.dp(8));
    TextView lbl=ReferenceUi.crisp(ReferenceUi.workspaceText(a,"目标链接",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),true));
    lbl.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    head.addView(lbl,new LinearLayout.LayoutParams(0,-2,1));
    head.addView(ReferenceUi.microTag(a,scheme.toUpperCase(Locale.ROOT),2),new LinearLayout.LayoutParams(-2,-2));
    card.addView(head,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout well=DesignUi.column(a);well.setBackground(new ReferenceUi.RecessedBoxDrawable(a,12f));
    well.setPadding(a.dp(12),a.dp(10),a.dp(12),a.dp(10));
    TextView target=ReferenceUi.mono(ReferenceUi.workspaceText(a,url,ReferenceUi.ACTION_SIZE,ReferenceUi.inkPrimary(),false));
    target.setTextIsSelectable(true);
    well.addView(target,new LinearLayout.LayoutParams(-1,-2));
    card.addView(well,new LinearLayout.LayoutParams(-1,-2));
    d.body.addView(card,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalFooterNote(d.body,"将交给手机中对应的外部应用处理此链接。");
    d.buttons("取消",d::dismiss,"打开",()->{d.dismiss();try{a.startActivity(new Intent(Intent.ACTION_VIEW,uri).addCategory(Intent.CATEGORY_BROWSABLE));}catch(ActivityNotFoundException missing){a.message("没有可以打开此链接的应用");}});
    d.show();
  }

  static void showAddressLongPress(BrowserActivity a){
    String currentUrl=a.selected!=null&&a.selected.url!=null?a.selected.url:"";
    String clipRaw=clipboardText(a);
    String clipTarget=null;
    if(!clipRaw.isEmpty()){
      try{
        String normalized=BrowserAddressPolicy.normalizeInput(clipRaw);
        if(!normalized.equals(currentUrl))clipTarget=normalized;
      }catch(IllegalArgumentException ignored){}
    }
    if(clipTarget==null){
      if(!currentUrl.isEmpty()){
        ClipboardManager cm=(ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE);
        if(cm!=null)cm.setPrimaryClip(ClipData.newPlainText("网址",currentUrl));
        a.message("已复制当前网址");
      }
      return;
    }
    final String goTarget=clipTarget;
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"地址栏快捷操作").asSheet();
    String preview=goTarget.startsWith("https://")?goTarget.substring(8):goTarget;
    if(preview.length()>42)preview=preview.substring(0,42)+"…";
    a.action(d,"粘贴并前往 · "+preview,()->a.go(goTarget));
    if(!currentUrl.isEmpty()){
      a.action(d,"复制当前网址",()->{
        ClipboardManager cm=(ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE);
        if(cm!=null)cm.setPrimaryClip(ClipData.newPlainText("网址",currentUrl));
        a.message("已复制当前网址");
      });
    }
    a.action(d,"打开网页窗口（"+a.tabs.size()+"/"+BrowserActivity.MAX_TABS+"）",a::showTabs);
    d.show();
  }

  static void showHomeQuickSheet(BrowserActivity a){
    if(a.destroyed||a.isFinishing())return;
    String currentHome=BrowserPreferences.home(a);
    java.util.List<BrowserHomePresets.CustomSite> customSites=BrowserPreferences.customHomeSites(a);
    String activeUrl=a.selected!=null&&a.selected.url!=null?a.selected.url:currentHome;

    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"主页与快捷入口")
        .subtitle("当前主页："+BrowserHomePresets.summary(currentHome,customSites))
        .asSheet();

    ReferenceUi.modalSection(d.body,"一键直达常用 AI 网页");
    LinearLayout grid=BrowserSettingsUi.buildBuiltInGrid(a,activeUrl,preset->{
      d.dismiss();
      a.go(preset.url);
    });
    d.body.addView(grid,new LinearLayout.LayoutParams(-1,-2));

    if(!customSites.isEmpty()){
      ReferenceUi.modalSection(d.body,"已收藏自定义主页");
      LinearLayout customGroup=ReferenceUi.modalGroup(a);
      for(int i=0;i<customSites.size();i++){
        if(i>0)customGroup.addView(ReferenceUi.modalDivider(a,54));
        final BrowserHomePresets.CustomSite site=customSites.get(i);
        ReferenceUi.modalSelectorRow(customGroup,"globe",site.name,BrowserHomePresets.hostLabel(site.url),
            site.url.equals(currentHome),()->{d.dismiss();a.go(site.url);});
      }
      d.body.addView(customGroup,new LinearLayout.LayoutParams(-1,-2));
    }

    ReferenceUi.modalSection(d.body,"当前环境默认主页");
    LinearLayout manage=ReferenceUi.modalGroup(a);
    String cleanActive=BrowserHomePresets.normalizeUrlOrEmpty(activeUrl);
    if(!cleanActive.isEmpty()&&!cleanActive.equals(currentHome)){
      String activeLabel=BrowserHomePresets.label(cleanActive,customSites);
      ReferenceUi.modalRowAction(manage,"star","将当前网页设为默认主页（"+activeLabel+"）",false,()->{
        d.dismiss();
        if(BrowserPreferences.saveHome(a,cleanActive)){
          a.onHomePreferenceChanged();
          a.showGestureHud("已将「"+activeLabel+"」设为本环境主页");
        }else{
          a.message("主页设置暂时无法保存，请重试");
        }
      });
    }
    BrowserHomePresets.Preset curHomePreset=BrowserHomePresets.match(currentHome);
    ReferenceUi.modalSelectorRow(manage,curHomePreset!=null?curHomePreset.glyph:"home","更改或自定义默认主页",
        BrowserHomePresets.label(currentHome,customSites),false,()->{
          d.dismiss();
          BrowserSettingsUi.show(a,a::onHomePreferenceChanged);
        });
    d.body.addView(manage,new LinearLayout.LayoutParams(-1,-2));
    d.show();
    ReferenceUi.staggerReveal(grid,28,120);
  }

  static void addQuickAddressChips(BrowserActivity a,LinearLayout parent,String currentUrl,java.util.function.Consumer<String> onSelect){
    java.util.LinkedHashMap<String,String> chips=new java.util.LinkedHashMap<>();
    String clipRaw=clipboardText(a);
    String pasteTarget=null;
    if(!clipRaw.isEmpty()){
      try{
        String normalized=BrowserAddressPolicy.normalizeInput(clipRaw);
        if(!normalized.equals(currentUrl))pasteTarget=normalized;
      }catch(IllegalArgumentException ignored){}
    }
    java.util.HashSet<String> seenLabels=new java.util.HashSet<>();
    String savedHome=BrowserPreferences.home(a);
    java.util.List<BrowserHomePresets.CustomSite> customSites=BrowserPreferences.customHomeSites(a);
    if(!savedHome.isEmpty()&&!BrowserHomePresets.isBuiltIn(savedHome)&&!savedHome.equals(currentUrl)){
      String homeLbl=BrowserHomePresets.label(savedHome,customSites);
      seenLabels.add(homeLbl.toLowerCase(java.util.Locale.ROOT));
      chips.put(savedHome,"主页 · "+homeLbl);
    }
    for(BrowserHomePresets.Preset preset:BrowserHomePresets.BUILT_IN){
      if(preset.url.equals(currentUrl)||chips.containsKey(preset.url))continue;
      seenLabels.add(preset.label.toLowerCase(java.util.Locale.ROOT));
      chips.put(preset.url,preset.label);
    }
    for(BrowserHomePresets.CustomSite site:customSites){
      if(site.url.equals(currentUrl)||chips.containsKey(site.url))continue;
      seenLabels.add(site.name.toLowerCase(java.util.Locale.ROOT));
      chips.put(site.url,site.name);
    }
    if(a.library!=null){
      JSONArray bm=a.library.list("bookmarks");
      for(int i=0;i<bm.length()&&chips.size()<10;i++){
        JSONObject row=bm.optJSONObject(i);if(row==null)continue;
        String u=row.optString("url");
        if(u.isEmpty()||u.equals(currentUrl)||chips.containsKey(u))continue;
        String lbl=shortLabel(row.optString("title"),u);
        seenLabels.add(lbl.toLowerCase(java.util.Locale.ROOT));
        chips.put(u,"★ "+lbl);
      }
      JSONArray hist=a.library.list("history");
      for(int i=0;i<hist.length()&&chips.size()<12;i++){
        JSONObject row=hist.optJSONObject(i);if(row==null)continue;
        String u=row.optString("url");
        if(u.isEmpty()||u.equals(currentUrl)||chips.containsKey(u))continue;
        String lbl=shortLabel("",u);
        if(!seenLabels.add(lbl.toLowerCase(java.util.Locale.ROOT)))continue;
        chips.put(u,lbl);
      }
    }
    if(pasteTarget==null&&chips.isEmpty())return;
    android.widget.HorizontalScrollView hsv=new android.widget.HorizontalScrollView(a);
    hsv.setHorizontalScrollBarEnabled(false);
    LinearLayout row=DesignUi.row(a);
    row.setPadding(0,a.dp(8),0,a.dp(2));
    if(pasteTarget!=null){
      final String target=pasteTarget;
      row.addView(quickChip(a,"粘贴并前往","clipboard",true,()->onSelect.accept(target)));
    }
    for(java.util.Map.Entry<String,String> entry:chips.entrySet()){
      final String target=entry.getKey();
      BrowserHomePresets.Preset matched=BrowserHomePresets.match(target);
      row.addView(quickChip(a,entry.getValue(),matched!=null?matched.glyph:null,false,()->onSelect.accept(target)));
    }
    hsv.addView(row);
    parent.addView(hsv,new LinearLayout.LayoutParams(-1,-2));
  }

  private static TextView quickChip(BrowserActivity a,String label,String glyph,boolean accent,Runnable onClick){
    TextView chip=ReferenceUi.crisp(ReferenceUi.workspaceText(a,label,12,accent?ReferenceUi.brandBlue():ReferenceUi.inkPrimary(),accent));
    chip.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,12.5f);
    chip.setTypeface(accent?ReferenceUi.TYPE_SEMIBOLD:ReferenceUi.TYPE_MEDIUM);
    chip.setGravity(Gravity.CENTER_VERTICAL);
    chip.setSingleLine(true);chip.setMaxLines(1);chip.setEllipsize(TextUtils.TruncateAt.END);
    chip.setMaxWidth(a.dp(170));
    chip.setPadding(a.dp(glyph!=null?10:12),a.dp(7),a.dp(12),a.dp(7));
    if(glyph!=null&&!glyph.isEmpty()){
      int iconTint=accent?ReferenceUi.brandBlue():chipGlyphTint(glyph);
      Ui.Icon lead=new Ui.Icon(glyph,iconTint);
      lead.duotone=true;lead.strokeWeight=1.82f;
      int sz=a.dp(14);lead.setBounds(0,0,sz,sz);
      chip.setCompoundDrawablesRelative(lead,null,null,null);
      chip.setCompoundDrawablePadding(a.dp(6));
    }
    ReferenceUi.AdaptiveSurface face=new ReferenceUi.AdaptiveSurface(a,16,
        accent?0x160067d8:0xfff6f7f9,accent?0x266da4ff:0xff232732,
        accent?0x280067d8:0x14111827,accent?0x3d6da4ff:0x1cffffff);
    chip.setBackground(new RippleDrawable(
        ColorStateList.valueOf(ReferenceUi.tone(0x140067d8,0x246da4ff)),face,
        new ReferenceUi.AdaptiveSurface(a,16,Color.WHITE,Color.WHITE)));
    chip.setClickable(true);chip.setFocusable(true);
    ReferenceUi.attachPressScale(chip,0.94f);
    chip.setOnClickListener(v->{ReferenceUi.hapticClick(v);onClick.run();});
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);
    lp.setMarginEnd(a.dp(7));
    chip.setLayoutParams(lp);
    return chip;
  }

  private static int chipGlyphTint(String glyph){
    boolean dark=AppAppearance.dark();
    switch(glyph){
      case "ai-antigravity":return dark?0xff84bdff:0xff005ce0;
      case "ai-chatgpt":return dark?0xff4de3a4:0xff0b7c4e;
      case "ai-claude":return dark?0xffffba66:0xffc25e04;
      case "ai-gemini":return dark?0xffb2a8ff:0xff4f43d4;
      default:return ReferenceUi.secondaryInk();
    }
  }

  private static String shortLabel(String title,String url){
    String candidate=title==null?"":title.trim();
    if(candidate.isEmpty()){
      try{Uri u=Uri.parse(url);if(u!=null&&u.getHost()!=null)candidate=u.getHost().replaceFirst("^www\\.","");}
      catch(RuntimeException ignored){}
    }
    if(candidate.isEmpty())candidate=url;
    return candidate.length()>18?candidate.substring(0,18)+"…":candidate;
  }

  static void showQrResultSheet(BrowserActivity a,QrScanPolicy.Result parsed){
    if(a==null||a.destroyed||a.isFinishing()||parsed==null||parsed.kind==QrScanPolicy.Kind.EMPTY)return;
    int slot=Profiles.slot(a);
    String envName=Profiles.display(a,slot);
    if(parsed.kind==QrScanPolicy.Kind.TOTP){
      ReferenceUi.Modal d=new ReferenceUi.Modal(a,"识别到 2FA 密钥")
          .subtitle(envName+" · 独立加密隔离")
          .asSheet();
      if(d.getWindow()!=null){
        d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
      }
      LinearLayout card=ReferenceUi.modalGroup(a);
      card.setPadding(a.dp(14),a.dp(12),a.dp(14),a.dp(12));
      String titleText=!parsed.totpIssuer.isEmpty()?parsed.totpIssuer:(!parsed.totpAccount.isEmpty()?parsed.totpAccount:"TOTP 动态验证码");
      TextView heading=ReferenceUi.crisp(ReferenceUi.workspaceText(a,titleText,15,ReferenceUi.inkPrimary(),true));
      heading.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
      card.addView(heading,new LinearLayout.LayoutParams(-1,-2));
      if(!parsed.totpAccount.isEmpty()&&!parsed.totpAccount.equals(titleText)){
        TextView acct=ReferenceUi.crisp(ReferenceUi.workspaceText(a,parsed.totpAccount,12,ReferenceUi.secondaryInk(),false));
        acct.setPadding(0,a.dp(3),0,0);
        card.addView(acct,new LinearLayout.LayoutParams(-1,-2));
      }
      String liveCode="";
      try{
        TotpGenerator.Result live=TotpGenerator.generate(parsed.rawText,System.currentTimeMillis());
        liveCode=live.code;
        LinearLayout otpWell=DesignUi.row(a);
        otpWell.setGravity(Gravity.CENTER_VERTICAL);
        otpWell.setBackground(new ReferenceUi.RecessedBoxDrawable(a,12f));
        otpWell.setPadding(a.dp(12),a.dp(10),a.dp(12),a.dp(10));
        TextView codeView=ReferenceUi.tabular(ReferenceUi.text(a,live.formattedCode,22,ReferenceUi.brandBlue(),true));
        codeView.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
        otpWell.addView(codeView,new LinearLayout.LayoutParams(0,-2,1));
        TextView rem=ReferenceUi.tabular(ReferenceUi.workspaceText(a,"剩余 "+live.remainingSec+"s",12,ReferenceUi.secondaryInk(),false));
        otpWell.addView(rem,new LinearLayout.LayoutParams(-2,-2));
        LinearLayout.LayoutParams owLp=new LinearLayout.LayoutParams(-1,-2);
        owLp.topMargin=a.dp(10);
        card.addView(otpWell,owLp);
      }catch(IllegalArgumentException ignored){}
      d.body.addView(card,new LinearLayout.LayoutParams(-1,-2));
      ReferenceUi.modalFooterNote(d.body,"保存后仅存储在「"+envName+"」专属 AES-256 加密密码本中，可一键自动填入当前网页。");
      final String codeToCopy=liveCode;
      d.buttons("复制动态码",()->{
        if(!codeToCopy.isEmpty()){
          try{
            ClipboardManager cm=(ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE);
            if(cm!=null)cm.setPrimaryClip(ClipData.newPlainText("2FA 验证码",codeToCopy));
            a.showGestureHud("已复制 6 位 2FA 动态码");
          }catch(RuntimeException ignored){}
        }
        d.dismiss();
      },"存入当前环境密码本",()->{
        d.dismiss();
        EnvironmentVaultUi.showScannedTotpModal(a,parsed.rawText);
      });
      d.show();
      return;
    }

    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"扫码结果").asSheet();
    if(!parsed.safetyHint.isEmpty()){
      LinearLayout warn=ReferenceUi.modalBanner(a,"info","已按文本安全展示",parsed.safetyHint,false);
      LinearLayout.LayoutParams wLp=new LinearLayout.LayoutParams(-1,-2);
      wLp.bottomMargin=a.dp(10);
      d.body.addView(warn,wLp);
    }
    LinearLayout box=DesignUi.column(a);
    box.setBackground(new ReferenceUi.RecessedBoxDrawable(a,14f));
    box.setPadding(a.dp(14),a.dp(12),a.dp(14),a.dp(12));
    TextView content=ReferenceUi.prose(ReferenceUi.workspaceText(a,parsed.rawText,14,ReferenceUi.inkPrimary(),false));
    content.setTextIsSelectable(true);
    box.addView(content,new LinearLayout.LayoutParams(-1,-2));
    d.body.addView(box,new LinearLayout.LayoutParams(-1,-2));

    LinearLayout extraGroup=ReferenceUi.modalActionCard(a);
    ReferenceUi.modalRowAction(extraGroup,"scan","继续扫一扫",false,()->{d.dismiss();a.openQrScanner();});
    LinearLayout.LayoutParams exLp=new LinearLayout.LayoutParams(-1,-2);
    exLp.topMargin=a.dp(10);
    d.body.addView(extraGroup,exLp);

    d.buttons("复制文本",()->{
      try{
        ClipboardManager cm=(ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE);
        if(cm!=null)cm.setPrimaryClip(ClipData.newPlainText("扫码文本",parsed.rawText));
        a.showGestureHud("已复制扫码内容");
      }catch(RuntimeException ignored){}
      d.dismiss();
    },"搜索此内容",()->{
      d.dismiss();
      a.go(QrScanPolicy.searchUrl(parsed.rawText));
    });
    d.show();
  }

  private static String clipboardText(Context c){
    try{
      ClipboardManager cm=(ClipboardManager)c.getSystemService(Context.CLIPBOARD_SERVICE);
      if(cm==null||!cm.hasPrimaryClip())return "";
      ClipData clip=cm.getPrimaryClip();
      if(clip==null||clip.getItemCount()==0)return "";
      CharSequence seq=clip.getItemAt(0).coerceToText(c);
      if(seq==null)return "";
      String s=seq.toString().trim();
      return s.length()>2048?"":s;
    }catch(RuntimeException ignored){return "";}
  }
}
