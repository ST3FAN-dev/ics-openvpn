/*
 * Distributed under the GNU GPL v2 with additional terms. For full terms see doc/LICENSE.txt
 */
package de.blinkt.openvpn.fragments;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.widget.EditText;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.preference.CheckBoxPreference;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceFragmentCompat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.TreeSet;

import de.blinkt.openvpn.R;
import de.blinkt.openvpn.VpnProfile;
import de.blinkt.openvpn.core.ConnectionCondition;
import de.blinkt.openvpn.core.ConnectionConditionNetwork;
import de.blinkt.openvpn.core.Preferences;

/** Shared editor for the global default and per-profile overrides. */
public final class ConnectionConditionPreferences {
    private final PreferenceFragmentCompat fragment;
    private final VpnProfile profile;
    private final ListPreference mode;
    private final PreferenceCategory wifiNames;
    private final Preference addCurrentWifi;
    private final Preference addManualWifi;
    private final Preference removeWifi;
    private final Preference permission;
    private final ActivityResultLauncher<String[]> permissionRequest;

    public ConnectionConditionPreferences(PreferenceFragmentCompat fragment, VpnProfile profile) {
        this.fragment = fragment;
        this.profile = profile;
        Context context = fragment.requireContext();
        permissionRequest = fragment.registerForActivityResult(
                new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                    onResume();
                    if (!ConnectionConditionNetwork.hasLocationPermission(fragment.requireContext()))
                        Toast.makeText(fragment.requireContext(), R.string.condition_permission_required,
                                Toast.LENGTH_LONG).show();
                });
        PreferenceCategory category = new PreferenceCategory(context);
        category.setKey("connection_condition_category");
        category.setTitle(R.string.connection_condition_title);
        fragment.getPreferenceScreen().addPreference(category);
        mode = new ListPreference(context);
        mode.setKey(ConnectionCondition.PREF_MODE);
        mode.setPersistent(false);
        mode.setTitle(R.string.connection_condition_mode);
        ArrayList<CharSequence> entries = new ArrayList<>();
        ArrayList<CharSequence> values = new ArrayList<>();
        if (profile != null) {
            entries.add(context.getString(R.string.condition_inherit));
            values.add(ConnectionCondition.INHERIT);
        }
        for (int label : new int[]{R.string.condition_none, R.string.condition_cellular,
                R.string.condition_not_cellular, R.string.condition_wifi, R.string.condition_not_wifi})
            entries.add(context.getString(label));
        values.addAll(Arrays.asList(ConnectionCondition.NONE, ConnectionCondition.CELLULAR,
                ConnectionCondition.NOT_CELLULAR, ConnectionCondition.WIFI, ConnectionCondition.NOT_WIFI));
        mode.setEntries(entries.toArray(new CharSequence[0]));
        mode.setEntryValues(values.toArray(new CharSequence[0]));
        mode.setSummaryProvider(ListPreference.SimpleSummaryProvider.getInstance());
        category.addPreference(mode);
        wifiNames = new PreferenceCategory(context);
        wifiNames.setKey(ConnectionCondition.PREF_SSIDS);
        wifiNames.setTitle(R.string.connection_condition_ssids);
        category.addPreference(wifiNames);
        addCurrentWifi = new Preference(context);
        addCurrentWifi.setKey("connection_condition_add_current_wifi");
        addCurrentWifi.setTitle(R.string.condition_add_current_wifi);
        addCurrentWifi.setOnPreferenceClickListener(pref -> {
            String name = ConnectionConditionNetwork.getConnectedWifiSsid(fragment.requireContext());
            if (name == null)
                Toast.makeText(fragment.requireContext(), R.string.condition_current_wifi_unknown, Toast.LENGTH_LONG).show();
            else
                addName(name);
            return true;
        });
        category.addPreference(addCurrentWifi);
        addManualWifi = new Preference(context);
        addManualWifi.setKey("connection_condition_add_manual_wifi");
        addManualWifi.setTitle(R.string.condition_add_manual_wifi);
        addManualWifi.setOnPreferenceClickListener(pref -> {
            showAddNameDialog();
            return true;
        });
        category.addPreference(addManualWifi);
        removeWifi = new Preference(context);
        removeWifi.setKey("connection_condition_remove_wifi");
        removeWifi.setTitle(R.string.condition_remove_wifi);
        removeWifi.setOnPreferenceClickListener(pref -> {
            showRemoveNamesDialog();
            return true;
        });
        category.addPreference(removeWifi);
        permission = new Preference(context);
        permission.setKey("connection_condition_permission");
        permission.setPersistent(false);
        permission.setTitle(R.string.condition_permission_title);
        permission.setOnPreferenceClickListener(pref -> {
            requestPermission();
            return true;
        });
        category.addPreference(permission);
        Preference explanation = new Preference(context);
        explanation.setSelectable(false);
        explanation.setSummary(R.string.condition_explanation);
        category.addPreference(explanation);
        mode.setOnPreferenceChangeListener((pref, value) -> {
            if (profile == null) {
                if (!preferences().edit().putString(ConnectionCondition.PREF_MODE, (String) value).commit())
                    return false;
            } else {
                profile.mConnectionCondition = (String) value;
            }
            notifyChanged();
            refresh();
            return true;
        });
        refresh();
    }

    private SharedPreferences preferences() {
        return Preferences.getDefaultSharedPreferences(fragment.requireContext());
    }

    private Set<String> ownNames(boolean disabled) {
        String text = profile == null ? preferences().getString(disabled
                ? ConnectionCondition.PREF_DISABLED_SSIDS : ConnectionCondition.PREF_SSIDS, "")
                : disabled ? profile.mConnectionConditionDisabledSsids : profile.mConnectionConditionSsids;
        return new LinkedHashSet<>(new ConnectionCondition(ConnectionCondition.NONE, text).ssids);
    }

    private boolean storeNames(Set<String> active, Set<String> disabled) {
        String activeText = TextUtils.join("\n", active);
        String disabledText = TextUtils.join("\n", disabled);
        if (profile == null) {
            if (!preferences().edit().putString(ConnectionCondition.PREF_SSIDS, activeText)
                    .putString(ConnectionCondition.PREF_DISABLED_SSIDS, disabledText).commit())
                return false;
        } else {
            profile.mConnectionConditionSsids = activeText;
            profile.mConnectionConditionDisabledSsids = disabledText;
        }
        notifyChanged();
        refresh();
        return true;
    }

    private void addName(String name) {
        Set<String> active = ownNames(false);
        Set<String> disabled = ownNames(true);
        active.add(name);
        disabled.remove(name);
        storeNames(active, disabled);
    }

    private void showAddNameDialog() {
        Context context = fragment.requireContext();
        EditText input = new EditText(context);
        input.setId(android.R.id.edit);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setSingleLine(true);
        input.setHint(R.string.connection_condition_ssids);
        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(R.string.condition_add_manual_wifi)
                .setMessage(R.string.condition_ssids_help)
                .setView(input)
                .setPositiveButton(android.R.string.ok, null)
                .setNegativeButton(android.R.string.cancel, null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String name = input.getText().toString();
            if (name.isEmpty() || name.contains("\n") || name.contains("\r")) {
                input.setError(context.getString(R.string.condition_invalid_wifi_name));
                return;
            }
            addName(name);
            dialog.dismiss();
        });
    }

    private void showRemoveNamesDialog() {
        Set<String> active = ownNames(false);
        Set<String> disabled = ownNames(true);
        TreeSet<String> all = new TreeSet<>(active);
        all.addAll(disabled);
        String[] names = all.toArray(new String[0]);
        boolean[] remove = new boolean[names.length];
        new AlertDialog.Builder(fragment.requireContext())
                .setTitle(R.string.condition_remove_wifi)
                .setMultiChoiceItems(names, remove, (dialog, which, checked) -> remove[which] = checked)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    for (int i = 0; i < names.length; i++) {
                        if (remove[i]) {
                            active.remove(names[i]);
                            disabled.remove(names[i]);
                        }
                    }
                    storeNames(active, disabled);
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    /** Recheck explicitly on returning from permission settings, without a periodic observer. */
    public void onResume() {
        refresh();
        notifyChanged();
    }

    public void refresh() {
        Context context = fragment.requireContext();
        SharedPreferences prefs = preferences();
        String globalMode = prefs.getString(ConnectionCondition.PREF_MODE, ConnectionCondition.NONE);
        String globalSsids = prefs.getString(ConnectionCondition.PREF_SSIDS, "");
        String selectedMode = profile == null ? globalMode : profile.mConnectionCondition;
        if (selectedMode == null)
            selectedMode = ConnectionCondition.INHERIT;
        mode.setValue(selectedMode);
        boolean inherited = profile != null && ConnectionCondition.INHERIT.equals(selectedMode);
        ConnectionCondition effective = inherited ? new ConnectionCondition(globalMode, globalSsids)
                : new ConnectionCondition(selectedMode, profile == null ? globalSsids : profile.mConnectionConditionSsids);
        Set<String> disabled = inherited ? new LinkedHashSet<>(new ConnectionCondition(ConnectionCondition.NONE,
                prefs.getString(ConnectionCondition.PREF_DISABLED_SSIDS, "")).ssids) : ownNames(true);
        TreeSet<String> all = new TreeSet<>(effective.ssids);
        all.addAll(disabled);
        wifiNames.removeAll();
        wifiNames.setVisible(effective.needsSsid());
        for (String name : all) {
            CheckBoxPreference entry = new CheckBoxPreference(context);
            entry.setTitle(name);
            entry.setKey("connection_condition_wifi_" + wifiNames.getPreferenceCount());
            entry.setPersistent(false);
            entry.setChecked(effective.ssids.contains(name));
            entry.setEnabled(!inherited);
            entry.setOnPreferenceChangeListener((pref, value) -> {
                Set<String> enabledNames = ownNames(false);
                Set<String> disabledNames = ownNames(true);
                if ((Boolean) value) {
                    enabledNames.add(name);
                    disabledNames.remove(name);
                } else {
                    enabledNames.remove(name);
                    disabledNames.add(name);
                }
                return storeNames(enabledNames, disabledNames);
            });
            wifiNames.addPreference(entry);
        }
        Preference hint = new Preference(context);
        hint.setSelectable(false);
        hint.setSummary(R.string.condition_wifi_list_help);
        wifiNames.addPreference(hint);
        addCurrentWifi.setVisible(effective.needsSsid());
        addManualWifi.setVisible(effective.needsSsid());
        removeWifi.setVisible(effective.needsSsid());
        String current = effective.needsSsid() ? ConnectionConditionNetwork.getConnectedWifiSsid(context) : null;
        addCurrentWifi.setSummary(current == null ? context.getString(R.string.condition_current_wifi_unknown) : current);
        addCurrentWifi.setEnabled(!inherited && current != null);
        addManualWifi.setEnabled(!inherited);
        removeWifi.setEnabled(!inherited && !all.isEmpty());
        permission.setVisible(effective.needsSsid());
        if (!ConnectionConditionNetwork.hasLocationPermission(context))
            permission.setSummary(R.string.condition_permission_required);
        else if (!ConnectionConditionNetwork.hasBackgroundLocationPermission(context))
            permission.setSummary(R.string.condition_background_required);
        else if (!ConnectionConditionNetwork.isLocationEnabled(context))
            permission.setSummary(R.string.condition_location_disabled);
        else
            permission.setSummary(R.string.condition_permission_granted);
    }

    private void notifyChanged() {
        Context context = fragment.requireContext();
        Intent changed = new Intent(ConnectionConditionNetwork.ACTION_CHANGED).setPackage(context.getPackageName());
        if (profile != null) {
            changed.putExtra(VpnProfile.EXTRA_PROFILEUUID, profile.getUUIDString());
            changed.putExtra(ConnectionConditionNetwork.EXTRA_MODE, profile.mConnectionCondition);
            changed.putExtra(ConnectionConditionNetwork.EXTRA_SSIDS, profile.mConnectionConditionSsids);
            changed.putExtra(ConnectionConditionNetwork.EXTRA_DISABLED_SSIDS, profile.mConnectionConditionDisabledSsids);
        } else {
            SharedPreferences prefs = preferences();
            changed.putExtra(ConnectionConditionNetwork.EXTRA_MODE,
                    prefs.getString(ConnectionCondition.PREF_MODE, ConnectionCondition.NONE));
            changed.putExtra(ConnectionConditionNetwork.EXTRA_SSIDS,
                    prefs.getString(ConnectionCondition.PREF_SSIDS, ""));
        }
        context.sendBroadcast(changed);
    }

    private void openAppSettings() {
        fragment.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", fragment.requireContext().getPackageName(), null)));
    }

    private void requestPermission() {
        Context context = fragment.requireContext();
        new AlertDialog.Builder(context)
                .setTitle(R.string.condition_permission_title)
                .setMessage(R.string.condition_permission_explanation)
                .setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton(R.string.condition_open_app_settings, (dialog, which) -> openAppSettings())
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    if (!ConnectionConditionNetwork.hasLocationPermission(context)) {
                        permissionRequest.launch(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION,
                                Manifest.permission.ACCESS_FINE_LOCATION});
                    } else if (!ConnectionConditionNetwork.hasBackgroundLocationPermission(context)) {
                        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q)
                            permissionRequest.launch(new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION});
                        else
                            openAppSettings();
                    } else if (!ConnectionConditionNetwork.isLocationEnabled(context)) {
                        fragment.startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
                    }
                }).show();
    }
}
