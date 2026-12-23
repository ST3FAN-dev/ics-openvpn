package de.blinkt.openvpn.core;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import de.blinkt.openvpn.VpnProfile;
import de.blinkt.openvpn.R;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class TestConnectionConditionManagement {
    private static class RecordingManagement extends OpenVpnManagementThread {
        final List<String> commands = new ArrayList<>();

        RecordingManagement() {
            super(new VpnProfile("Condition hold test"), Robolectric.buildService(OpenVPNService.class).get());
        }

        @Override
        public boolean managementCommand(String command) {
            commands.add(command);
            return true;
        }
    }

    @Test
    public void resumeAndReconnectCannotReleaseABlockedHold() throws Exception {
        RecordingManagement management = new RecordingManagement();
        AtomicBoolean allowed = new AtomicBoolean(false);
        management.setPauseCallback(allowed::get);
        Field waiting = OpenVpnManagementThread.class.getDeclaredField("mWaitingForRelease");
        waiting.setAccessible(true);
        waiting.setBoolean(management, true);

        management.resume();
        management.reconnect();
        assertFalse(management.commands.contains("hold release\n"));
        assertTrue(waiting.getBoolean(management));

        allowed.set(true);
        management.resume();
        assertTrue(management.commands.contains("hold release\n"));
        assertFalse(waiting.getBoolean(management));
    }

    @Test
    public void lateRestartStateCannotOverwriteConnectionConditionPause() throws Exception {
        RecordingManagement management = new RecordingManagement();
        management.setPauseCallback(() -> false);
        management.pause(OpenVPNManagement.pauseReason.connectionCondition);
        Method command = OpenVpnManagementThread.class.getDeclaredMethod("processCommand", String.class);
        command.setAccessible(true);
        command.invoke(management, ">HOLD:Waiting for hold release:0");
        command.invoke(management, ">STATE:1798055765,RECONNECTING,SIGUSR1,,,,,");

        Context context = ApplicationProvider.getApplicationContext();
        assertEquals(context.getString(R.string.state_connection_condition),
                VpnStatus.getLastCleanLogMessage(context));
        assertFalse(management.commands.contains("hold release\n"));
    }
}
