# Connection conditions

The global default is in the app settings under **Connection conditions**. A profile
can override it in **Edit profile → Advanced → Connection conditions**, including an
explicit **No restriction** override. Existing profiles inherit the global default;
the initial default is unrestricted.

Available rules:

* Using mobile data.
* Not using mobile data.
* Connected to one of the listed Wi-Fi SSIDs.
* Not connected to any of the listed Wi-Fi SSIDs.

Mobile rules use the active underlying data connection. SSID rules check the actual
Wi-Fi association, including when a running VPN still reports its previous mobile
underlying network during a switch. Matching is exact and case-sensitive.

Each saved SSID has a checkbox. Only checked names participate in the rule;
unchecked names remain saved and can be re-enabled later. **Add connected Wi-Fi
network** copies the current name; **Add Wi-Fi name manually** adds a single name.
There is no import of the system's saved networks or automatic discovery history.
Existing names entered with the previous multiline editor become checked rows.
With no checked names, a positive Wi-Fi rule allows no Wi-Fi networks and a negative
Wi-Fi rule excludes none. An unknown SSID blocks a Wi-Fi rule with active entries.

A start request whose condition is not met stays pending. A connected VPN pauses
when its condition ceases to be met, and resumes when the condition is satisfied
again. Existing manual pause, screen-off pause, disconnect, boot and always-on
settings still apply. Conditions do not start a VPN that the user has stopped and
do not select a different profile. This is connection automation, not a firewall
or kill switch; Android's always-on/lockdown behaviour and the profile's persistent
TUN setting remain separate.

The existing DeviceStateReceiver evaluates the condition on connectivity/Wi-Fi
events. Settings edits, returning from permission settings and system location
changes also trigger a recheck. There is no polling, new network callback or
separate monitoring service. Global edits carry the new values to the VPN process
to avoid relying on deprecated cross-process SharedPreferences reloads.

OpenVPN 2 uses SIGUSR1 to enter its management hold. The raw native log can therefore
say "process restarting" while paused. A late RECONNECTING event must not replace
the connection-condition pause status. The app logs its rule decision, evaluated
transport, SSID match status and triggering event, without logging raw SSID names.

## Wi-Fi permissions

The Wi-Fi rules expose an **Allow Wi-Fi name detection** preference. Android requires
precise location permission and enabled system location for reading SSIDs. On
Android 10+, this implementation also requires background location permission so
the rule does not depend on whether the settings activity is visible. Grant it
separately after the foreground permission; Android 11+ requires **Allow all the
time** in app settings. The preference can open the corresponding settings.

There are no GPS position requests or Wi-Fi scans. Mobile-data rules need no
location permission. If the active connection is not Wi-Fi, a configured negative
Wi-Fi rule can be evaluated without reading an SSID.

## Testing

```
gradlew.bat :main:testUiOvpn23DebugUnitTest --tests "*TestConnectionCondition*"
gradlew.bat :main:assembleUiOvpn23Debug
```

On a test device, check both OpenVPN 2 and OpenVPN 3:

1. Start with the condition false: no server connection, status waiting for the condition.
2. Make it true: connection starts automatically. Make it false again: VPN pauses.
3. Switch between two listed SSIDs, an unlisted SSID, mobile data and offline mode.
4. Repeat with the negated rules.
5. Pause manually, then make the network condition true: it must stay manually paused.
6. Revoke precise/background location or disable system location while on Wi-Fi:
   both Wi-Fi rules must wait. Restore permission/location: automatic recovery.
7. Set a global rule and test inherited profiles, a profile override and an explicit
   unrestricted profile. Change the rule while the VPN is running.
8. Disconnect while waiting: subsequent network changes must not restart that session.
9. Restart the app and confirm that profile-specific rules persist.
