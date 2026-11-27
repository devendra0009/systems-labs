package com.systemslab.flashsale.activity;

/**
 * Turns request headers into a short label for the activity feed.
 */
public final class ClientLabel {

  private ClientLabel() {}

  public static String from(String labClient, String userAgent) {
    if (labClient != null && !labClient.isBlank()) {
      return labClient.trim();
    }
    if (userAgent == null || userAgent.isBlank()) {
      return "unknown";
    }
    String ua = userAgent.toLowerCase();
    if (ua.contains("k6")) {
      return "k6";
    }
    if (ua.contains("mozilla") || ua.contains("chrome") || ua.contains("firefox") || ua.contains("edg")) {
      return "browser";
    }
    if (ua.contains("curl")) {
      return "curl";
    }
    return userAgent.length() > 40 ? userAgent.substring(0, 40) + "…" : userAgent;
  }
}
