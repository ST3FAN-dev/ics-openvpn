package de.blinkt.openvpn.core;

import org.junit.Test;

import static de.blinkt.openvpn.core.ConnectionCondition.*;
import static org.junit.Assert.*;

public class TestConnectionCondition {
    @Test
    public void unrestrictedPreservesExistingBehaviourIncludingOffline() {
        for (Transport transport : Transport.values())
            assertTrue(new ConnectionCondition(NONE, "").allows(transport, null));
    }

    @Test
    public void cellularRulesUseTheActiveTransport() {
        for (Transport transport : Transport.values()) {
            assertEquals(transport == Transport.CELLULAR,
                    new ConnectionCondition(CELLULAR, "").allows(transport, null));
            assertEquals(transport == Transport.WIFI || transport == Transport.OTHER,
                    new ConnectionCondition(NOT_CELLULAR, "").allows(transport, null));
        }
    }

    @Test
    public void wifiListMatchesExactlyAndSupportsMultipleNames() {
        ConnectionCondition condition = new ConnectionCondition(WIFI, "Home\r\nOffice\nCafe, upstairs\n spaced \n");
        assertTrue(condition.allows(Transport.WIFI, "Home"));
        assertTrue(condition.allows(Transport.WIFI, "Office"));
        assertTrue(condition.allows(Transport.WIFI, "Cafe, upstairs"));
        assertTrue(condition.allows(Transport.WIFI, " spaced "));
        assertFalse(condition.allows(Transport.WIFI, "home"));
        assertFalse(condition.allows(Transport.WIFI, "spaced"));
        assertFalse(condition.allows(Transport.CELLULAR, "Home"));
    }

    @Test
    public void negatedWifiAllowsOtherNamesAndOtherConnectedTransports() {
        ConnectionCondition condition = new ConnectionCondition(NOT_WIFI, "Home\nOffice");
        assertFalse(condition.allows(Transport.WIFI, "Home"));
        assertFalse(condition.allows(Transport.WIFI, "Office"));
        assertTrue(condition.allows(Transport.WIFI, "Hotel"));
        assertTrue(condition.allows(Transport.CELLULAR, null));
        assertTrue(condition.allows(Transport.OTHER, null));
    }

    @Test
    public void unknownWifiNameCannotSatisfyEitherWifiRule() {
        for (String mode : new String[]{WIFI, NOT_WIFI})
            assertFalse(new ConnectionCondition(mode, "Home").allows(Transport.WIFI, null));
    }

    @Test
    public void emptyPositiveListsAndUnknownModesBlockConnections() {
        for (Transport transport : Transport.values()) {
            assertFalse(new ConnectionCondition(WIFI, "\n").allows(transport, "Home"));
            assertEquals(transport != Transport.DISCONNECTED,
                    new ConnectionCondition(NOT_WIFI, null).allows(transport, "Home"));
            assertFalse(new ConnectionCondition("unrecognised", "Home").allows(transport, "Home"));
        }
    }

    @Test
    public void disablingAllWifiExclusionsRemovesTheWifiRestriction() {
        assertTrue(new ConnectionCondition(NOT_WIFI, "").allows(Transport.WIFI, null));
        assertTrue(new ConnectionCondition(NOT_WIFI, "").allows(Transport.CELLULAR, null));
        assertFalse(new ConnectionCondition(WIFI, "").allows(Transport.WIFI, "Home"));
    }

    @Test
    public void offlineNeverSatisfiesAnEnabledRuleIncludingNegation() {
        for (String mode : new String[]{CELLULAR, NOT_CELLULAR, WIFI, NOT_WIFI})
            assertFalse(new ConnectionCondition(mode, "Home").allows(Transport.DISCONNECTED, "Home"));
    }

    @Test
    public void oldProfilesAndExplicitInheritanceUseGlobalSettings() {
        for (String profileMode : new String[]{null, INHERIT}) {
            ConnectionCondition condition = resolve(profileMode, "Ignored", WIFI, "Global");
            assertTrue(condition.allows(Transport.WIFI, "Global"));
            assertFalse(condition.allows(Transport.WIFI, "Ignored"));
        }
    }

    @Test
    public void profileCanOverrideOrDisableTheGlobalRule() {
        assertTrue(resolve(NONE, "", WIFI, "Global").allows(Transport.CELLULAR, null));
        ConnectionCondition override = resolve(WIFI, "Private", NOT_WIFI, "Global");
        assertTrue(override.allows(Transport.WIFI, "Private"));
        assertFalse(override.allows(Transport.WIFI, "Global"));
    }

    @Test
    public void normalisesAndroidSsidWithoutChangingTheName() {
        assertNull(normalizeSsid(null));
        assertNull(normalizeSsid("<unknown ssid>"));
        assertNull(normalizeSsid(""));
        assertEquals("Home", normalizeSsid("\"Home\""));
        assertEquals(" spaced ", normalizeSsid("\" spaced \""));
        assertEquals("a\"b", normalizeSsid("\"a\"b\""));
        assertEquals("Home", normalizeSsid("Home"));
    }
}
