package de.blinkt.openvpn.core;

import android.Manifest;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.SupplicantState;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.location.LocationManager;
import android.os.Looper;

import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockMakers;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowNetworkInfo;
import org.robolectric.shadows.ShadowWifiInfo;

import java.time.Duration;

import de.blinkt.openvpn.VpnProfile;

import static de.blinkt.openvpn.core.ConnectionCondition.*;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class TestConnectionConditionReceiver {
    private Application context;
    private ConnectivityManager connectivity;
    private OpenVPNManagement management;
    private VpnProfile profile;
    private DeviceStateReceiver receiver;

    @Before
    public void setup() {
        context = ApplicationProvider.getApplicationContext();
        Preferences.getDefaultSharedPreferences(context).edit().clear().commit();
        connectivity = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        Shadows.shadowOf(connectivity).setNetworkInfo(ConnectivityManager.TYPE_WIFI,
                ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.DISCONNECTED,
                        ConnectivityManager.TYPE_WIFI, 0, true, false));
        management = mock(OpenVPNManagement.class, withSettings().mockMaker(MockMakers.PROXY));
        profile = new VpnProfile("Condition test");
    }

    @After
    public void teardown() {
        if (receiver != null)
            receiver.close();
    }

    private void network(int type) {
        NetworkInfo info = ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED,
                type, 0, true, true);
        Shadows.shadowOf(connectivity).setActiveNetworkInfo(info);
    }

    private void start(String mode) {
        profile.mConnectionCondition = mode;
        receiver = new DeviceStateReceiver(management, context, profile);
        receiver.networkStateChange(context);
        clearInvocations(management);
    }

    @Test
    public void initialConditionAlreadyBlocksTheManagementCallback() {
        network(ConnectivityManager.TYPE_WIFI);
        profile.mConnectionCondition = CELLULAR;
        receiver = new DeviceStateReceiver(management, context, profile);
        assertFalse(receiver.shouldBeRunning());
        receiver.networkStateChange(context);
        verify(management).pause(OpenVPNManagement.pauseReason.connectionCondition);
        verify(management, never()).resume();
        verify(management, never()).networkChange(anyBoolean());
    }

    @Test
    public void becomingAllowedConnectsAndLosingTheConditionPausesImmediately() {
        network(ConnectivityManager.TYPE_WIFI);
        start(CELLULAR);
        network(ConnectivityManager.TYPE_MOBILE);
        receiver.networkStateChange(context);
        assertTrue(receiver.shouldBeRunning());
        verify(management).networkChange(false);
        clearInvocations(management);
        network(ConnectivityManager.TYPE_WIFI);
        receiver.networkStateChange(context);
        assertFalse(receiver.shouldBeRunning());
        verify(management).pause(OpenVPNManagement.pauseReason.connectionCondition);
        verify(management, never()).resume();
    }

    @Test
    public void repeatedBlockedEventsDoNotRestartTheCore() {
        network(ConnectivityManager.TYPE_WIFI);
        start(CELLULAR);
        receiver.networkStateChange(context);
        receiver.networkStateChange(context);
        verifyNoInteractions(management);
    }

    @Test
    public void networkChangesDoNotUndoManualPause() {
        network(ConnectivityManager.TYPE_WIFI);
        start(CELLULAR);
        receiver.userPause(true);
        clearInvocations(management);
        network(ConnectivityManager.TYPE_MOBILE);
        receiver.networkStateChange(context);
        assertTrue(receiver.isUserPaused());
        assertFalse(receiver.shouldBeRunning());
        verify(management, never()).resume();
        verify(management, never()).networkChange(anyBoolean());
        receiver.userPause(false);
        assertTrue(receiver.shouldBeRunning());
        verify(management).resume();
    }

    @Test
    public void manualResumeCannotBypassACondition() {
        network(ConnectivityManager.TYPE_WIFI);
        start(CELLULAR);
        receiver.userPause(true);
        receiver.userPause(false);
        assertFalse(receiver.shouldBeRunning());
        verify(management, never()).resume();
    }

    @Test
    public void ignoreNetworkStateDoesNotBypassTheCondition() {
        Preferences.getDefaultSharedPreferences(context).edit().putBoolean("ignorenetstate", true).commit();
        network(ConnectivityManager.TYPE_WIFI);
        start(CELLULAR);
        assertFalse(receiver.shouldBeRunning());
        network(ConnectivityManager.TYPE_MOBILE);
        receiver.networkStateChange(context);
        assertTrue(receiver.shouldBeRunning());
        verify(management).resume();
    }

    @Test
    public void globalChangesApplyToInheritedProfiles() {
        network(ConnectivityManager.TYPE_WIFI);
        start(null);
        assertTrue(receiver.shouldBeRunning());
        Preferences.getDefaultSharedPreferences(context).edit().putString(PREF_MODE, CELLULAR).commit();
        receiver.onReceive(context, new Intent(ConnectionConditionNetwork.ACTION_CHANGED));
        assertFalse(receiver.shouldBeRunning());
        verify(management).pause(OpenVPNManagement.pauseReason.connectionCondition);
    }

    @Test
    public void profileOverrideIsIndependentOfTheGlobalSetting() {
        network(ConnectivityManager.TYPE_WIFI);
        start(NONE);
        Preferences.getDefaultSharedPreferences(context).edit().putString(PREF_MODE, CELLULAR).commit();
        receiver.onReceive(context, new Intent(ConnectionConditionNetwork.ACTION_CHANGED));
        assertTrue(receiver.shouldBeRunning());
        verify(management, never()).pause(any());
    }

    @Test
    public void screenOnCannotResumeABlockedConnection() {
        network(ConnectivityManager.TYPE_WIFI);
        start(CELLULAR);
        receiver.onReceive(context, new Intent(Intent.ACTION_SCREEN_ON));
        assertFalse(receiver.shouldBeRunning());
        verify(management, never()).resume();
    }

    @Test
    public void missingLocationPermissionBlocksBothSsidRules() {
        Shadows.shadowOf(context).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION);
        network(ConnectivityManager.TYPE_WIFI);
        profile.mConnectionConditionSsids = "Home";
        for (String mode : new String[]{WIFI, NOT_WIFI}) {
            start(mode);
            assertFalse(receiver.shouldBeRunning());
            receiver.close();
        }
    }

    @Test
    public void removingTheConditionResumesTheSameNetwork() {
        network(ConnectivityManager.TYPE_WIFI);
        start(CELLULAR);
        receiver.onReceive(context, new Intent(ConnectionConditionNetwork.ACTION_CHANGED)
                .putExtra(VpnProfile.EXTRA_PROFILEUUID, profile.getUUIDString())
                .putExtra(ConnectionConditionNetwork.EXTRA_MODE, NONE));
        assertTrue(receiver.shouldBeRunning());
        verify(management).networkChange(false);
    }

    @Test
    public void ignoredNetworkStateStillReleasesTheInitialGate() {
        Preferences.getDefaultSharedPreferences(context).edit().putBoolean("ignorenetstate", true).commit();
        network(ConnectivityManager.TYPE_WIFI);
        profile.mConnectionCondition = NONE;
        receiver = new DeviceStateReceiver(management, context, profile);
        receiver.networkStateChange(context);
        assertTrue(receiver.shouldBeRunning());
        verify(management).resume();
    }

    @Test
    public void closingReceiverCancelsTheExistingDisconnectTimer() {
        network(ConnectivityManager.TYPE_MOBILE);
        start(NONE);
        Shadows.shadowOf(connectivity).setActiveNetworkInfo(null);
        receiver.networkStateChange(context);
        receiver.close();
        assertFalse(receiver.shouldBeRunning());
        network(ConnectivityManager.TYPE_WIFI);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(30));
        verifyNoInteractions(management);
    }

    @Test
    public void existingWifiBroadcastPausesEvenWhenVpnStillReportsMobile() {
        Shadows.shadowOf(context).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION);
        Shadows.shadowOf((LocationManager) context.getSystemService(Context.LOCATION_SERVICE)).setLocationEnabled(true);
        WifiManager wifi = (WifiManager) context.getSystemService(Context.WIFI_SERVICE);
        WifiInfo info = ShadowWifiInfo.newInstance();
        Shadows.shadowOf(info).setSupplicantState(SupplicantState.DISCONNECTED);
        Shadows.shadowOf(wifi).setConnectionInfo(info);
        network(ConnectivityManager.TYPE_MOBILE);
        profile.mConnectionConditionSsids = "Home";
        start(NOT_WIFI);
        assertTrue(receiver.shouldBeRunning());

        Shadows.shadowOf(info).setSSID("Home");
        Shadows.shadowOf(info).setSupplicantState(SupplicantState.COMPLETED);
        receiver.onReceive(context, new Intent(WifiManager.NETWORK_STATE_CHANGED_ACTION));
        assertFalse(receiver.shouldBeRunning());
        verify(management).pause(OpenVPNManagement.pauseReason.connectionCondition);
        verify(management, never()).resume();

        clearInvocations(management);
        Shadows.shadowOf(info).setSupplicantState(SupplicantState.DISCONNECTED);
        receiver.onReceive(context, new Intent(WifiManager.NETWORK_STATE_CHANGED_ACTION));
        assertTrue(receiver.shouldBeRunning());
        verify(management).resume();
    }

    @Test
    public void globalEventValuesApplyWithoutRelyingOnCrossProcessPreferenceReload() {
        network(ConnectivityManager.TYPE_WIFI);
        start(null);
        receiver.onReceive(context, new Intent(ConnectionConditionNetwork.ACTION_CHANGED)
                .putExtra(ConnectionConditionNetwork.EXTRA_MODE, CELLULAR));
        assertFalse(receiver.shouldBeRunning());
        assertEquals(NONE, Preferences.getDefaultSharedPreferences(context).getString(PREF_MODE, NONE));
    }
}
