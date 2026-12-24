package local.pocketchat;

final class BrowserToolsUi {
  final BrowserToolsComposeSheet panel;
  BrowserToolsUi(BrowserActivity a){panel=new BrowserToolsComposeSheet(a);}
  void navigationState(boolean back,boolean forward,boolean loading){panel.navigationState(back,forward,loading);}
}
