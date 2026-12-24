package local.pocketchat;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;

/** Shared entry from Settings and command search. */
final class FeedbackUi {
  static final String DRAFT="feedbackDraftV1";
  static void open(Activity activity){FeedbackComposeSheet.show(activity);}

  static void copy(Activity activity,String value){
    ClipboardManager clipboard=activity.getSystemService(ClipboardManager.class);
    if(clipboard!=null)clipboard.setPrimaryClip(ClipData.newPlainText("反馈内容",value));
  }
}
