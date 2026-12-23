package de.blinkt.openvpn.core;

import android.content.DialogInterface;
import android.os.Bundle;
import android.widget.EditText;
import android.Manifest;
import android.content.Context;
import android.location.LocationManager;
import android.net.wifi.SupplicantState;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.FragmentActivity;
import androidx.preference.CheckBoxPreference;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceFragmentCompat;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.Shadows;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowWifiInfo;

import de.blinkt.openvpn.R;
import de.blinkt.openvpn.VpnProfile;
import de.blinkt.openvpn.fragments.ConnectionConditionPreferences;

import static de.blinkt.openvpn.core.ConnectionCondition.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class TestConnectionConditionPreferences {
    private ActivityController<FragmentActivity> activity;

    public static class Editor extends PreferenceFragmentCompat {
        VpnProfile profile;

        @Override
        public void onCreatePreferences(Bundle state, String rootKey) {
            setPreferenceScreen(getPreferenceManager().createPreferenceScreen(requireContext()));
            new ConnectionConditionPreferences(this, profile);
        }
    }

    private Editor editor(VpnProfile profile) {
        activity = Robolectric.buildActivity(FragmentActivity.class);
        activity.get().setTheme(R.style.blinkt);
        activity.setup();
        Editor editor = new Editor();
        editor.profile = profile;
        activity.get().getSupportFragmentManager().beginTransaction().add(editor, "editor").commitNow();
        return editor;
    }

    @After
    public void teardown() {
        if (activity != null)
            activity.pause().stop().destroy();
    }

    private CheckBoxPreference row(Editor editor, String name) {
        PreferenceCategory list = editor.findPreference(PREF_SSIDS);
        assertNotNull(list);
        for (int i = 0; i < list.getPreferenceCount(); i++) {
            Preference entry = list.getPreference(i);
            if (entry instanceof CheckBoxPreference && name.contentEquals(entry.getTitle()))
                return (CheckBoxPreference) entry;
        }
        throw new AssertionError("Missing Wi-Fi row: " + name);
    }

    private void addManual(Editor editor, String name) {
        Preference add = editor.findPreference("connection_condition_add_manual_wifi");
        assertNotNull(add);
        add.performClick();
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        EditText input = dialog.findViewById(android.R.id.edit);
        assertNotNull(input);
        input.setText(name);
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
    }

    @Test
    public void oldProfileNamesAppearAsCheckedRows() {
        VpnProfile profile = new VpnProfile("Old settings");
        profile.mConnectionCondition = WIFI;
        profile.mConnectionConditionSsids = "Home\nOffice";
        Editor editor = editor(profile);
        assertTrue(row(editor, "Home").isChecked());
        assertTrue(row(editor, "Office").isChecked());
    }

    @Test
    public void uncheckedProfileEntryRemainsSavedAndCanBeReactivated() {
        VpnProfile profile = new VpnProfile("Checkbox test");
        profile.mConnectionCondition = NOT_WIFI;
        profile.mConnectionConditionSsids = "Home";
        Editor editor = editor(profile);
        assertTrue(row(editor, "Home").callChangeListener(false));
        assertEquals("", profile.mConnectionConditionSsids);
        assertEquals("Home", profile.mConnectionConditionDisabledSsids);
        assertFalse(row(editor, "Home").isChecked());
        assertTrue(row(editor, "Home").callChangeListener(true));
        assertEquals("Home", profile.mConnectionConditionSsids);
        assertEquals("", profile.mConnectionConditionDisabledSsids);
        assertTrue(row(editor, "Home").isChecked());
    }

    @Test
    public void globalCheckboxesPersistActiveAndInactiveNamesSeparately() {
        Editor editor = editor(null);
        var prefs = Preferences.getDefaultSharedPreferences(activity.get());
        prefs.edit().clear().commit();
        ListPreference mode = editor.findPreference(PREF_MODE);
        assertNotNull(mode);
        mode.callChangeListener(NOT_WIFI);
        addManual(editor, "Home");
        addManual(editor, "Office");
        row(editor, "Home").callChangeListener(false);
        assertEquals("Office", prefs.getString(PREF_SSIDS, null));
        assertEquals("Home", prefs.getString(PREF_DISABLED_SSIDS, null));
        assertFalse(row(editor, "Home").isChecked());
        assertTrue(row(editor, "Office").isChecked());
    }

    @Test
    public void addingAnInactiveNameReactivatesItWithoutCreatingADuplicate() {
        VpnProfile profile = new VpnProfile("Saved name");
        profile.mConnectionCondition = NOT_WIFI;
        profile.mConnectionConditionDisabledSsids = "Home";
        Editor editor = editor(profile);
        addManual(editor, "Home");
        assertEquals("Home", profile.mConnectionConditionSsids);
        assertEquals("", profile.mConnectionConditionDisabledSsids);
        assertTrue(row(editor, "Home").isChecked());
        assertEquals(2, ((PreferenceCategory) editor.findPreference(PREF_SSIDS)).getPreferenceCount());
    }

    @Test
    public void inheritedRowsAreReadOnlyAndProfileNamesAreKept() {
        Editor editor = editor(new VpnProfile("Inherited"));
        var prefs = Preferences.getDefaultSharedPreferences(activity.get());
        prefs.edit().putString(PREF_MODE, NOT_WIFI).putString(PREF_SSIDS, "Home").commit();
        editor.profile.mConnectionConditionSsids = "Private";
        ListPreference mode = editor.findPreference(PREF_MODE);
        assertNotNull(mode);
        mode.callChangeListener(INHERIT);
        assertFalse(row(editor, "Home").isEnabled());
        mode.callChangeListener(WIFI);
        assertTrue(row(editor, "Private").isEnabled());
        assertEquals("Private", editor.profile.mConnectionConditionSsids);
    }

    @Test
    public void currentWifiCanBeAddedWithoutTypingAndIsNotDuplicated() {
        Editor editor = editor(null);
        Shadows.shadowOf(activity.get().getApplication()).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION);
        Shadows.shadowOf((LocationManager) activity.get().getSystemService(Context.LOCATION_SERVICE)).setLocationEnabled(true);
        WifiInfo info = ShadowWifiInfo.newInstance();
        Shadows.shadowOf(info).setSSID("Home");
        Shadows.shadowOf(info).setSupplicantState(SupplicantState.COMPLETED);
        Shadows.shadowOf((WifiManager) activity.get().getSystemService(Context.WIFI_SERVICE)).setConnectionInfo(info);
        ListPreference mode = editor.findPreference(PREF_MODE);
        assertNotNull(mode);
        mode.callChangeListener(NOT_WIFI);
        Preference add = editor.findPreference("connection_condition_add_current_wifi");
        assertNotNull(add);
        assertTrue(add.isEnabled());
        add.performClick();
        add.performClick();
        assertEquals("Home", Preferences.getDefaultSharedPreferences(activity.get()).getString(PREF_SSIDS, null));
        assertTrue(row(editor, "Home").isChecked());
    }
}
