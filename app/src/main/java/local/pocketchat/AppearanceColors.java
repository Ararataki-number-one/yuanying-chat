package local.pocketchat;

/** Reversible presentation palette. Images and website pixels are never filtered. */
final class AppearanceColors {
  static final String SYSTEM="system",LIGHT="default_light",DARK="obsidian_dark",WARM="warm_studio";
  static final int DAY=1,NIGHT=2,SAND=3;

  // Semantic key, Daylight, Obsidian, Warm Studio, then aliases for existing
  // native views. All presentations of a role must map to the same row.
  static final int[][] PAIRS={
    {0xfff4f7fb,0xfff5f5f7,0xff111216,0xfff4efe6,0xfff2f2f7,0xff0c0c0f,0xfff4f6fa,0xfff2f3f6,0xff0d0e12,0xff121318},
    {0xffffffff,0xffffffff,0xff1b1d23,0xfffbf8f2,0xff1c1c1e,0xff171a21,0xff1b1e26,0xfffbfcfe,0xff1c1f27},
    {0xfff8fafc,0xfff3f4f6,0xff262830,0xffebe3d5,0xfff7f7f9,0xff242427,0xfff3f4f8,0xff111319,0xffeef1f6,0xff242834,0xffe8ebf1,0xff141720,0xffe8eaef,0xff252935,0xff232732,
        0xffeef0f4,0xff272c37,0xfff1f3f6,0xfff2f3f7,0xfff2f4f8,0xff1e222c,0xfff4f5f8,0xff222631,
        0xfff5f6f8,0xff1f2430,0xfff7f8fb,0xff20242e},
    {0xffe0e7f0,0xffe1e2e6,0xff393c45,0xffddd3c2,0xffe0e0e5,0xff3a3a3e,0xffe1e5ec,0xff313847},
    {0xff172033,0xff1b1b1f,0xfff4f4f6,0xff2b241d,0xff1e293b,0xff141518,0xfff3f4f7,0xff16171a,0xfff6f7f9},
    {0xff64748b,0xff68686e,0xffb2b6c2,0xff6e6255,0xff686873,0xffaaaab4,0xff565b66,0xffa4aab6,0xff4e535e,0xff949ba8,0xffd0d4de,0xff4a4e59,0xff9fa5b2},
    {0xff2468f2,0xff0067d8,0xff91beff,0xffb96b2b,0xff82b3ff,0xff2563eb,0xff6da4ff},
    {0xff16845b,0xff187344,0xff70cf97,0xff2a7a56,0xff1c7c48,0xff0f7344,0xff34d38b,0xff047857,0xff34d399,0xff15804e},
    {0xffc93747,0xffc52a3a,0xffff8c96,0xffc44536,0xffc41c24,0xffff7a82,0xffb91c1c,0xfff87171},
    {0xfff9fbfe,0xfffafafc,0xff15161b,0xfff8f4ec,0xff111114,0xfff7f8fa,0xff13151c},
    {0xffedf4ff,0xffeaf2ff,0xff22334c,0xfff3e6d6,0xff1c2d49,0xffeaf1ff,0xff15243a,0xff1b2b44,0xff18253a,
        0xffeef4ff,0xff1a2436,0xff19263a,0xff1b2638,0xfff0f6ff,0xff19253a,0xfff3f8ff,0xff1a263b},
    {0xffa96c0a,0xff986000,0xffedc074,0xff99551c,0xffb45309,0xfffbbf24},
    {0xfff0f2f6,0xffeeeef2,0xff29292d,0xffe9e1d4},
    {0xfff0f5ff,0xffedf3ff,0xff20304b,0xfff5e7d7},
    {0xfff5f9ff,0xfff2f6ff,0xff202c40,0xfff6ecdf,0xff172133,0xff172233},
    {0xfff7faff,0xfff6f8ff,0xff26344a,0xfff7efe3},
    {0xffcfe0ff,0xffd4e2fa,0xff3e5272,0xffe7cba9},
    {0xffd4e3ff,0xffd9e5fa,0xff435674,0xffe8ceb0,0xff2d4466},
    {0xff8fb4ff,0xff8fb4ff,0xff638bd1,0xffd7a374,0xff4675b8,0xff99bdff,0xff3a639c},
    {0xfffff1f2,0xfffff0f1,0xff38262c,0xfffce6df,0xfffff3f4,0xff241518},
    {0xffedf9f2,0xfff1fbf5,0xff13221c,0xffe8f1e5,0xff162922},
    {0xfffff2e5,0xfffff6e6,0xff2b2214,0xfffaecd9,0xff2f2214,0xfffff8f0,0xff261c12},
    {0xffedf5ff,0xfff1f5fd,0xff25334a,0xfff8ebdb},
    {0xfffecdd3,0xfffecdd3,0xff69404b,0xffefbfaf},
    {0xff1268ff,0xff0064d2,0xff075fcb,0xff934c19,0xff1a64d4},
    {0xff0052b4,0xff0052b4,0xff8cbaff,0xff8c4918},
    {0xffd97706,0xffd97706,0xffff852e,0xffbe681b},
    {0xffb54200,0xffb54200,0xffffaa66,0xff914512},
    {0xff8c919c,0xff8c919c,0xff787f8d,0xff8e806d},
    {0xffdc2626,0xffc32230,0xffd42a36,0xffac372c},
    {0xff374151,0xff374151,0xffc2c7d4,0xff534739},
    {0xff5f6673,0xff5f6673,0xff8d94a3,0xff756654}
  };

  static String mode(String value){
    if("light".equals(value)||LIGHT.equals(value))return LIGHT;
    if("dark".equals(value)||DARK.equals(value))return DARK;
    return WARM.equals(value)?WARM:SYSTEM;
  }

  static boolean ownsUi(String app,String process){
    if(app==null||process==null)return false;
    if(process.equals(app)||process.equals(app+":engine_restart"))return true;
    for(int i=1;i<8;i++)if(process.equals(app+":profile"+i))return true;
    return false;
  }

  static int palette(String value,boolean systemDark){
    String selected=mode(value);
    if(WARM.equals(selected))return SAND;
    return DARK.equals(selected)||SYSTEM.equals(selected)&&systemDark?NIGHT:DAY;
  }
  static boolean dark(String value,boolean systemDark){return palette(value,systemDark)==NIGHT;}
  static int color(int value,boolean dark){return color(value,dark?NIGHT:DAY);}
  static int text(int value,boolean dark){return text(value,dark?NIGHT:DAY);}

  static int color(int value,int palette){
    int alpha=value&0xff000000;
    if(alpha==0)return value;
    int opaque=value|0xff000000;
    // Preserve white highlights and shadows on translucent glass.
    if(opaque==0xffffffff&&opaque!=value)return value;
    for(int[] role:PAIRS)for(int candidate:role)
      if(opaque==candidate)return alpha|(role[palette]&0x00ffffff);
    return value;
  }

  static int text(int value,int palette){
    // Keep white labels on solid actions and the brand screen.
    if((value&0x00ffffff)==0xffffff)return value;
    if((value&0x00ffffff)==0&&(value>>>24)>0)return (color(0xff172033,palette)&0x00ffffff)|(value&0xff000000);
    return color(value,palette);
  }
}
