/*
 * Distributed under the GNU GPL v2 with additional terms. For full terms see doc/LICENSE.txt
 */
package de.blinkt.openvpn.core;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/** A connection rule independent of Android's permission and network APIs. */
public final class ConnectionCondition {
    public static final String INHERIT = "inherit";
    public static final String NONE = "none";
    public static final String CELLULAR = "cellular";
    public static final String NOT_CELLULAR = "not_cellular";
    public static final String WIFI = "wifi";
    public static final String NOT_WIFI = "not_wifi";
    public static final String PREF_MODE = "connection_condition";
    public static final String PREF_SSIDS = "connection_condition_ssids";
    public static final String PREF_DISABLED_SSIDS = "connection_condition_disabled_ssids";

    public enum Transport { DISCONNECTED, CELLULAR, WIFI, OTHER }

    public final String mode;
    public final Set<String> ssids;

    public ConnectionCondition(String mode, String ssids) {
        this.mode = mode == null ? NONE : mode;
        LinkedHashSet<String> names = new LinkedHashSet<>();
        if (ssids != null) {
            // SSIDs may contain commas and leading/trailing spaces. Only newlines separate names.
            for (String name : ssids.split("\\r?\\n")) {
                if (!name.isEmpty())
                    names.add(name);
            }
        }
        this.ssids = Collections.unmodifiableSet(names);
    }

    public static ConnectionCondition resolve(String profileMode, String profileSsids,
                                              String globalMode, String globalSsids) {
        if (profileMode == null || INHERIT.equals(profileMode))
            return new ConnectionCondition(globalMode, globalSsids);
        return new ConnectionCondition(profileMode, profileSsids);
    }

    public boolean isRestricted() {
        return !NONE.equals(mode);
    }

    public boolean needsSsid() {
        return WIFI.equals(mode) || NOT_WIFI.equals(mode);
    }

    public boolean allows(Transport transport, String ssid) {
        if (NONE.equals(mode))
            return true;
        if (transport == Transport.DISCONNECTED)
            return false;
        return switch (mode) {
            case CELLULAR -> transport == Transport.CELLULAR;
            case NOT_CELLULAR -> transport != Transport.CELLULAR;
            case WIFI -> transport == Transport.WIFI && ssid != null && ssids.contains(ssid);
            // Unknown/redacted Wi-Fi names must never satisfy a negative rule.
            case NOT_WIFI -> ssids.isEmpty() || transport != Transport.WIFI
                    || (ssid != null && !ssids.contains(ssid));
            default -> false;
        };
    }

    public static String normalizeSsid(String ssid) {
        if (ssid == null || ssid.isEmpty() || "<unknown ssid>".equals(ssid))
            return null;
        if (ssid.length() >= 2 && ssid.startsWith("\"") && ssid.endsWith("\""))
            return ssid.length() == 2 ? null : ssid.substring(1, ssid.length() - 1);
        return ssid;
    }
}
