package de.blinkt.openvpn.core;

import android.Manifest;
import android.app.Application;
import android.content.Context;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.SupplicantState;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowNetworkInfo;
import org.robolectric.shadows.ShadowWifiInfo;

import static de.blinkt.openvpn.core.ConnectionCondition.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class TestConnectionConditionNetwork {
    private Application context;
    private WifiInfo wifi;
    private NetworkInfo staleMobile;

    @Before
    public void setup() {
        context = ApplicationProvider.getApplicationContext();
        Shadows.shadowOf(context).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION);
        Shadows.shadowOf((LocationManager) context.getSystemService(Context.LOCATION_SERVICE)).setLocationEnabled(true);
        wifi = ShadowWifiInfo.newInstance();
        Shadows.shadowOf(wifi).setSSID("Home");
        Shadows.shadowOf(wifi).setSupplicantState(SupplicantState.COMPLETED);
        Shadows.shadowOf((WifiManager) context.getSystemService(Context.WIFI_SERVICE)).setConnectionInfo(wifi);
        staleMobile = ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED,
                ConnectivityManager.TYPE_MOBILE, 0, true, true);
    }

    @Test
    public void wifiRulesUseThePhysicalAssociationInsteadOfStaleVpnTransport() {
        assertFalse(ConnectionConditionNetwork.isAllowed(context, new ConnectionCondition(NOT_WIFI, "Home"), staleMobile));
        assertTrue(ConnectionConditionNetwork.isAllowed(context, new ConnectionCondition(WIFI, "Home"), staleMobile));
        assertTrue(ConnectionConditionNetwork.isAllowed(context, new ConnectionCondition(NOT_WIFI, "Office"), staleMobile));
    }

    @Test
    public void unreadableWifiNameDoesNotBypassTheExclusionOnAStaleMobileNetwork() {
        Shadows.shadowOf(context).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION);
        assertFalse(ConnectionConditionNetwork.isAllowed(context, new ConnectionCondition(NOT_WIFI, "Home"), staleMobile));
        assertFalse(ConnectionConditionNetwork.isAllowed(context, new ConnectionCondition(WIFI, "Home"), staleMobile));
    }

    @Test
    public void disconnectedWifiDoesNotReuseItsPreviousName() {
        Shadows.shadowOf(wifi).setSupplicantState(SupplicantState.DISCONNECTED);
        assertNull(ConnectionConditionNetwork.getConnectedWifiSsid(context));
    }

    @Test
    public void evaluationExplainsTheDecisionWithoutLoggingTheNetworkName() {
        var result = ConnectionConditionNetwork.evaluate(context, new ConnectionCondition(NOT_WIFI, "Home"), staleMobile);
        assertFalse(result.allowed);
        assertEquals(Transport.WIFI, result.transport);
        assertEquals("listed", result.ssidStatus);
    }
}
