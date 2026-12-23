/*
 * Distributed under the GNU GPL v2 with additional terms. For full terms see doc/LICENSE.txt
 */
package de.blinkt.openvpn.core;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.net.wifi.SupplicantState;
import android.os.Build;
import android.provider.Settings;

import de.blinkt.openvpn.VpnProfile;

/** Evaluates network events: active data transport for mobile rules, physical association for SSID rules. */
public final class ConnectionConditionNetwork {
    public static final String ACTION_CHANGED = "de.blinkt.openvpn.CONNECTION_CONDITION_CHANGED";
    public static final String EXTRA_MODE = "condition_mode";
    public static final String EXTRA_SSIDS = "condition_ssids";
    public static final String EXTRA_DISABLED_SSIDS = "condition_disabled_ssids";

    private ConnectionConditionNetwork() {}

    public static ConnectionCondition getCondition(Context context, VpnProfile profile) {
        SharedPreferences prefs = Preferences.getDefaultSharedPreferences(context);
        return ConnectionCondition.resolve(profile.mConnectionCondition, profile.mConnectionConditionSsids,
                prefs.getString(ConnectionCondition.PREF_MODE, ConnectionCondition.NONE),
                prefs.getString(ConnectionCondition.PREF_SSIDS, ""));
    }

    public static boolean hasLocationPermission(Context context) {
        return context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean hasBackgroundLocationPermission(Context context) {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
                context.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                        == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean isLocationEnabled(Context context) {
        LocationManager manager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
            return manager != null && manager.isLocationEnabled();
        return Settings.Secure.getInt(context.getContentResolver(), Settings.Secure.LOCATION_MODE,
                Settings.Secure.LOCATION_MODE_OFF) != Settings.Secure.LOCATION_MODE_OFF;
    }

    @SuppressWarnings("deprecation")
    public static boolean isAllowed(Context context, ConnectionCondition condition, NetworkInfo info) {
        return evaluate(context, condition, info).allowed;
    }

    public static final class Evaluation {
        public final boolean allowed;
        public final ConnectionCondition.Transport transport;
        public final String ssidStatus;

        private Evaluation(boolean allowed, ConnectionCondition.Transport transport, String ssidStatus) {
            this.allowed = allowed;
            this.transport = transport;
            this.ssidStatus = ssidStatus;
        }
    }

    @SuppressWarnings("deprecation")
    public static Evaluation evaluate(Context context, ConnectionCondition condition, NetworkInfo info) {
        ConnectionCondition.Transport transport = ConnectionCondition.Transport.DISCONNECTED;
        String ssid = null;
        if (info != null && info.isConnected()) {
            transport = switch (info.getType()) {
                case ConnectivityManager.TYPE_WIFI -> ConnectionCondition.Transport.WIFI;
                case ConnectivityManager.TYPE_MOBILE, ConnectivityManager.TYPE_MOBILE_DUN,
                     ConnectivityManager.TYPE_MOBILE_HIPRI, ConnectivityManager.TYPE_MOBILE_MMS,
                     ConnectivityManager.TYPE_MOBILE_SUPL -> ConnectionCondition.Transport.CELLULAR;
                // A VPN or unknown transport cannot establish the underlying network condition.
                case ConnectivityManager.TYPE_VPN -> ConnectionCondition.Transport.DISCONNECTED;
                default -> ConnectionCondition.Transport.OTHER;
            };
        }
        if (condition.needsSsid()) {
            // A VPN's legacy active NetworkInfo can lag behind a Wi-Fi switch. SSID rules
            // refer to the physical Wi-Fi association, independently of that cached transport.
            WifiInfo wifi = getConnectedWifiInfo(context);
            ConnectivityManager connectivity = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo wifiNetwork = connectivity == null ? null : connectivity.getNetworkInfo(ConnectivityManager.TYPE_WIFI);
            if (wifi != null || (wifiNetwork != null && wifiNetwork.isConnected()))
                transport = ConnectionCondition.Transport.WIFI;
            if (transport == ConnectionCondition.Transport.WIFI && hasBackgroundLocationPermission(context))
                ssid = readSsid(context, wifi);
        }
        String ssidStatus = transport != ConnectionCondition.Transport.WIFI || !condition.needsSsid()
                ? "not-needed" : ssid == null ? "unavailable" : condition.ssids.contains(ssid) ? "listed" : "not-listed";
        return new Evaluation(condition.allows(transport, ssid), transport, ssidStatus);
    }

    /** Foreground editor access does not require the separate background permission. */
    public static String getConnectedWifiSsid(Context context) {
        return readSsid(context, getConnectedWifiInfo(context));
    }

    private static String readSsid(Context context, WifiInfo wifi) {
        if (!hasLocationPermission(context) || !isLocationEnabled(context))
            return null;
        return wifi == null ? null : ConnectionCondition.normalizeSsid(wifi.getSSID());
    }

    @SuppressLint("MissingPermission")
    @SuppressWarnings("deprecation")
    private static WifiInfo getConnectedWifiInfo(Context context) {
        try {
            WifiManager manager = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            WifiInfo wifi = manager == null ? null : manager.getConnectionInfo();
            return wifi == null || wifi.getSupplicantState() != SupplicantState.COMPLETED
                    ? null : wifi;
        } catch (SecurityException ignored) {
            // Permission may have been revoked between checking and reading the SSID.
            return null;
        }
    }
}
