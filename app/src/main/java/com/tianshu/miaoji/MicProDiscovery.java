package com.tianshu.miaoji;

import java.util.Locale;

/** Match the advertised and cached system names independently. */
final class MicProDiscovery {
  private MicProDiscovery() {}
  static String displayName(String advertisedName, String systemName) {
    return displayName(advertisedName, systemName, false, null);
  }
  static String displayName(String advertisedName, String systemName, boolean hasFamilyService, byte[] manufacturerData) {
    if (matches(advertisedName)) return advertisedName.trim();
    if (matches(systemName)) return systemName.trim();
    // Both known Mic Pro transmitters advertise BE80 and this manufacturer prefix.
    // The manufacturer company id (0002) is removed by Android before this call.
    byte[] prefix={0x02,0x00,0x54,0x45,0x41,0x10,0x01};
    if (!hasFamilyService || manufacturerData == null || manufacturerData.length < prefix.length) return null;
    for (int i=0;i<prefix.length;i++) if (manufacturerData[i]!=prefix[i]) return null;
    String suffix=advertisedName==null||advertisedName.trim().isEmpty()?systemName:advertisedName;
    return "Insta360 Mic Pro"+(suffix==null||suffix.trim().isEmpty()?"":" · "+suffix.trim());
  }
  private static boolean matches(String name) {
    return name != null && name.trim().toLowerCase(Locale.ROOT).startsWith("insta360 mic pro");
  }
}
