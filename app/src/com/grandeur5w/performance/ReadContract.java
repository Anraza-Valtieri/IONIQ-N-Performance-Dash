package com.grandeur5w.performance;

/** Only the V039 read/cache-listener subset used by this screen. */
public final class ReadContract {

  private ReadContract() {}

  public static final String SYSTEM_SERVICE = "com.hkmc.micom.system",
    SYSTEM_DESCRIPTOR = "com.hkmc.micom.ISystemService";
  public static final String BCM_SERVICE = "com.hkmc.micom.bcm",
    BCM_DESCRIPTOR = "com.hkmc.bcm.IBCMService";
  public static final String HSCAN_SERVICE = "tm_hscan_service",
    HSCAN_DESCRIPTOR =
      "com.hkmc.telematics.hscan.tm_interface.ITM_HSCANService";
  public static final String DATC_SERVICE = "com.hkmc.micom.datc",
    DATC_DESCRIPTOR = "com.hkmc.datc.IDATCService",
    DATC_LISTENER_DESCRIPTOR = "com.hkmc.datc.IDATCListener";
  public static final String USM_SERVICE = "com.hkmc.micom.usm",
    USM_DESCRIPTOR = "com.hkmc.usm.IUSMService";

  public static boolean allowedEndpoint(String service, String descriptor) {
    return (
      (SYSTEM_SERVICE.equals(service) &&
        SYSTEM_DESCRIPTOR.equals(descriptor)) ||
      (BCM_SERVICE.equals(service) && BCM_DESCRIPTOR.equals(descriptor)) ||
      (HSCAN_SERVICE.equals(service) && HSCAN_DESCRIPTOR.equals(descriptor)) ||
      (DATC_SERVICE.equals(service) && DATC_DESCRIPTOR.equals(descriptor)) ||
      (USM_SERVICE.equals(service) && USM_DESCRIPTOR.equals(descriptor))
    );
  }

  public static boolean allowedRead(
    String service,
    int code,
    boolean floating
  ) {
    return (
      (SYSTEM_SERVICE.equals(service) && code == 34 && !floating) ||
      (BCM_SERVICE.equals(service) &&
        ((code == 46 && !floating) || (code == 47 && floating))) ||
      (DATC_SERVICE.equals(service) &&
        !floating &&
        (code == 3 || code == 12)) ||
      (USM_SERVICE.equals(service) && code == 494 && !floating)
    );
  }

  public static boolean allowedCacheListener(String service, int code) {
    return DATC_SERVICE.equals(service) && (code == 1 || code == 2);
  }
}
