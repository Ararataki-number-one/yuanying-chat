package local.pocketchat;

import android.view.View;

final class BrowserFeedbackController {
  private final BrowserActivity host;
  private Runnable hideGestureHudTask;
  private Runnable hideNoticeTask;
  private android.animation.ObjectAnimator progressAnimator;

  BrowserFeedbackController(BrowserActivity host) { this.host = host; }

  static boolean isTransientNotice(String text){
    if(text==null||text.isEmpty())return false;
    return text.startsWith("已")||text.startsWith("当前网页自测已完成")
        ||text.startsWith("当前已是系统默认浏览器")||text.startsWith("拦截配置未发生变化");
  }
  void message(String text){
    if(host.destroyed||host.notice==null||host.noticePill==null)return;
    if(hideNoticeTask!=null){host.fingerprintMain.removeCallbacks(hideNoticeTask);hideNoticeTask=null;}
    String next=text==null?"":text;
    if(host.fullscreenMode||next.isEmpty()){
      host.notice.setText("");
      if(host.noticeSpinner!=null)host.noticeSpinner.setVisibility(View.GONE);
      ReferenceUi.animateSlideVisibility(host.noticePill,false,-8f);
      return;
    }
    boolean same=next.contentEquals(host.notice.getText())&&host.noticePill.getVisibility()==View.VISIBLE;
    host.notice.setText(next);
    if(host.noticeSpinner!=null)host.noticeSpinner.setVisibility(next.startsWith("正在")?View.VISIBLE:View.GONE);
    if(!same)ReferenceUi.animateSlideVisibility(host.noticePill,true,-8f);
    if(isTransientNotice(next)){
      final String token=next;
      hideNoticeTask=()->{
        hideNoticeTask=null;
        if(!host.destroyed&&host.notice!=null&&host.noticePill!=null&&token.contentEquals(host.notice.getText())){
          host.notice.setText("");
          if(host.noticeSpinner!=null)host.noticeSpinner.setVisibility(View.GONE);
          ReferenceUi.animateSlideVisibility(host.noticePill,false,-8f);
        }
      };
      host.fingerprintMain.postDelayed(hideNoticeTask,3400L);
    }
  }

  void showGestureHud(String text,int direction){
    if(host.destroyed||host.gestureHud==null||text==null||text.isEmpty())return;
    if(hideGestureHudTask!=null)host.fingerprintMain.removeCallbacks(hideGestureHudTask);
    host.gestureHud.animate().cancel();
    host.gestureHud.setText(text);
    host.gestureHud.setVisibility(View.VISIBLE);
    if(ReferenceUi.animationsEnabled()){
      float dx=direction==0?0f:(direction<0?-host.dp(10):host.dp(10));
      host.gestureHud.setAlpha(0f);
      host.gestureHud.setTranslationX(dx);
      host.gestureHud.setTranslationY(host.dp(8));
      host.gestureHud.setScaleX(0.92f);host.gestureHud.setScaleY(0.92f);
      host.gestureHud.animate().alpha(1f).translationX(0f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(215).setInterpolator(ReferenceUi.SPRING_BOUNCE).start();
    }else{
      host.gestureHud.setAlpha(1f);host.gestureHud.setTranslationX(0f);host.gestureHud.setTranslationY(0f);host.gestureHud.setScaleX(1f);host.gestureHud.setScaleY(1f);
    }
    hideGestureHudTask=()->{
      hideGestureHudTask=null;
      if(host.destroyed||host.gestureHud==null)return;
      if(ReferenceUi.animationsEnabled()){
        host.gestureHud.animate().alpha(0f).translationY(host.dp(5)).scaleX(0.96f).scaleY(0.96f).setDuration(185).setInterpolator(ReferenceUi.SPRING_OUT).withEndAction(()->{
          if(!host.destroyed&&host.gestureHud!=null&&hideGestureHudTask==null)host.gestureHud.setVisibility(View.GONE);
        }).start();
      }else{
        host.gestureHud.setVisibility(View.GONE);
      }
    };
    host.fingerprintMain.postDelayed(hideGestureHudTask,1100L);
  }

  void setLoadingProgress(int target){
    if(host.destroyed||host.progress==null)return;
    int clamped=Math.max(0,Math.min(100,target));
    if(host.fullscreenMode){
      if(progressAnimator!=null){progressAnimator.cancel();progressAnimator=null;}
      host.progress.animate().cancel();
      host.progress.setVisibility(View.GONE);
      return;
    }
    if(clamped<100){
      host.progress.animate().cancel();
      host.progress.setAlpha(1f);
      if(host.progress.getVisibility()!=View.VISIBLE){
        host.progress.setProgress(Math.min(clamped,12));
        host.progress.setVisibility(View.VISIBLE);
      }
      int cur=host.progress.getProgress();
      if(ReferenceUi.animationsEnabled()&&clamped>cur){
        if(progressAnimator!=null)progressAnimator.cancel();
        progressAnimator=android.animation.ObjectAnimator.ofInt(host.progress,"progress",cur,clamped);
        progressAnimator.setDuration(150);
        progressAnimator.setInterpolator(ReferenceUi.DAMPED);
        progressAnimator.start();
      }else{
        if(progressAnimator!=null){progressAnimator.cancel();progressAnimator=null;}
        host.progress.setProgress(clamped);
      }
    }else{
      if(progressAnimator!=null){progressAnimator.cancel();progressAnimator=null;}
      if(host.progress.getVisibility()==View.VISIBLE&&ReferenceUi.animationsEnabled()){
        int cur=host.progress.getProgress();
        Runnable fadeOut=()->{
          if(host.destroyed||host.progress==null||host.lastProgressValue<100)return;
          host.progress.animate().cancel();
          host.progress.animate().alpha(0f).setDuration(190).setInterpolator(ReferenceUi.SPRING_OUT).withEndAction(()->{
            if(!host.destroyed&&host.progress!=null&&host.lastProgressValue>=100){
              host.progress.setVisibility(View.GONE);
              host.progress.setAlpha(1f);
              host.progress.setProgress(0);
            }
          }).start();
        };
        if(cur<98){
          progressAnimator=android.animation.ObjectAnimator.ofInt(host.progress,"progress",cur,100);
          progressAnimator.setDuration(135);
          progressAnimator.setInterpolator(ReferenceUi.SPRING_OUT);
          progressAnimator.addListener(new android.animation.AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(android.animation.Animator animation){
              if(progressAnimator==animation)progressAnimator=null;
              fadeOut.run();
            }
          });
          progressAnimator.start();
        }else{
          host.progress.setProgress(100);
          fadeOut.run();
        }
      }else{
        host.progress.setVisibility(View.GONE);
        host.progress.setAlpha(1f);
        host.progress.setProgress(0);
      }
    }
  }

  void cancelProgress(){
    if(progressAnimator!=null){progressAnimator.cancel();progressAnimator=null;}
  }
}
