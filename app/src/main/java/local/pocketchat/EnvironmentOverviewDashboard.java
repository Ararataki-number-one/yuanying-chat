package local.pocketchat;

final class EnvironmentOverviewDashboard {
  private EnvironmentOverviewDashboard() {}
  static String flag(String region){return flag("",region);}
  static String flag(String code,String region){
    String iso=code!=null&&!code.isEmpty()?code:NetworkCountryHint.code(region);
    String f=NetworkCountryHint.flag(iso);
    if(!f.isEmpty())return f;
    String[] places={"日本","香港","台湾","新加坡","美国","英国","德国","法国","韩国","加拿大","澳大利亚","荷兰"},flags={"🇯🇵","🇭🇰","🇹🇼","🇸🇬","🇺🇸","🇬🇧","🇩🇪","🇫🇷","🇰🇷","🇨🇦","🇦🇺","🇳🇱"};
    if(region!=null)for(int i=0;i<places.length;i++)if(region.contains(places[i]))return flags[i];
    return "◎";
  }
}
