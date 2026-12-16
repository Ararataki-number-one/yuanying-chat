package local.pocketchat;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.Locale;

/** Quiet native surfaces shared by the download list and its empty state. */
final class DownloadWorkspaceStyle {
  private DownloadWorkspaceStyle(){}

  static TextView text(Context context,String value,int size,int color,boolean strong){
    return ReferenceUi.workspaceText(context,value,size,color,strong);
  }

  static void readable(TextView view){
    ReferenceUi.readable(view);
  }

  static Drawable card(Context context){
    return new ReferenceUi.CardSurfaceDrawable(context,20f);
  }

  static LinearLayout tabs(Context context,int selected,java.util.function.IntConsumer choose){
    return ReferenceUi.workspaceTabs(context,new String[]{"全部","进行中","已完成","失败"},selected,choose);
  }

  static void search(EditText input){
    Context context=input.getContext();readable(input);input.setTextSize(14.5f);
    input.setTextColor(ReferenceUi.inkPrimary());input.setHintTextColor(ReferenceUi.secondaryInk());
    input.setMinHeight(DesignUi.dp(context,46));input.setMinimumHeight(DesignUi.dp(context,46));
    input.setBackground(new ReferenceUi.FieldWell(context));
    Ui.Icon lens=new Ui.Icon("search",ReferenceUi.secondaryInk());
    lens.setBounds(0,0,DesignUi.dp(context,16),DesignUi.dp(context,16));
    input.setCompoundDrawables(lens,null,null,null);
    input.setCompoundDrawablePadding(DesignUi.dp(context,8));
    input.setPadding(DesignUi.dp(context,13),DesignUi.dp(context,10),DesignUi.dp(context,input.length()==0?13:50),DesignUi.dp(context,10));
  }

  /** Decorative type marks use the effective name already tracked by row binding. */
  static String savedGlyph(String name){
    String lower=name.toLowerCase(Locale.ROOT);int dot=lower.lastIndexOf('.');
    String extension=dot<0?"":lower.substring(dot+1);
    switch(extension){
      case "png":case "jpg":case "jpeg":case "gif":case "webp":case "heic":case "heif":case "bmp":case "svg":case "avif":return "image";
      case "pdf":return "file-pdf";
      case "txt":case "md":case "markdown":case "log":case "csv":case "tsv":case "json":case "jsonl":case "xml":case "yaml":case "yml":return "file-text";
      case "zip":case "7z":case "rar":case "tar":case "gz":case "tgz":case "bz2":case "xz":return "file-archive";
      default:return "file";
    }
  }

  static int savedColor(String name){
    if("image".equals(savedGlyph(name)))return ReferenceUi.greenInk();
    return name.toLowerCase(Locale.ROOT).endsWith(".pdf")?ReferenceUi.amberInk():ReferenceUi.brandBlue();
  }

  static void empty(LinearLayout box,String title,String detail,String action,Runnable run){
    Context context=box.getContext();
    LinearLayout state=DesignUi.column(context);state.setGravity(Gravity.CENTER_HORIZONTAL);
    state.setBackground(new ReferenceUi.CardSurfaceDrawable(context,20f));
    state.setPadding(DesignUi.dp(context,24),DesignUi.dp(context,32),DesignUi.dp(context,24),DesignUi.dp(context,28));
    ImageView symbol=new ImageView(context);
    symbol.setImageDrawable(new ReferenceUi.IconTileDrawable(context,"tray",42,false,false));
    symbol.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    state.addView(symbol,new LinearLayout.LayoutParams(DesignUi.dp(context,42),DesignUi.dp(context,42)));
    TextView heading=ReferenceUi.crisp(text(context,title,16,ReferenceUi.inkPrimary(),true));
    heading.setTypeface(ReferenceUi.TYPE_SEMIBOLD);heading.setGravity(Gravity.CENTER);
    heading.setPadding(0,DesignUi.dp(context,14),0,0);state.addView(heading);
    TextView explanation=ReferenceUi.prose(text(context,detail,ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));
    explanation.setGravity(Gravity.CENTER);
    explanation.setPadding(0,DesignUi.dp(context,6),0,0);state.addView(explanation);
    if(run!=null){
      Button button=DesignUi.button(context,action,false,()->{ReferenceUi.hapticClick(state);run.run();});
      ReferenceUi.stylePill(button,false,false);
      button.setMinHeight(DesignUi.dp(context,40));button.setMinimumHeight(DesignUi.dp(context,40));
      button.setPadding(DesignUi.dp(context,18),DesignUi.dp(context,8),DesignUi.dp(context,18),DesignUi.dp(context,8));
      LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,-2);p.topMargin=DesignUi.dp(context,16);
      state.addView(button,p);
    }
    LinearLayout.LayoutParams cardLp=new LinearLayout.LayoutParams(-1,-2);cardLp.topMargin=DesignUi.dp(context,10);
    box.addView(state,cardLp);
  }
}
