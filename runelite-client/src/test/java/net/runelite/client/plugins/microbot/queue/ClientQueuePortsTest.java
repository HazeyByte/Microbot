package net.runelite.client.plugins.microbot.queue;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import net.runelite.client.plugins.microbot.util.security.ProfileWorld.Membership;
import org.junit.Test;
import static org.junit.Assert.*;

public class ClientQueuePortsTest {
    static final String PLUGIN = "net.runelite.client.plugins.microbot.anvil.AnvilPlugin";

    private static Map<String, Object> health(long stalledMs) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("stalledMs", stalledMs);
        return h;
    }

    @Test public void heartbeatMappedFromScriptClassesInPluginPackage() {
        Map<String, Map<String, Object>> all = new LinkedHashMap<>();
        all.put("net.runelite.client.plugins.microbot.anvil.AnvilScript", health(4_000));
        all.put("net.runelite.client.plugins.microbot.anvil.sub.BankScript", health(1_000));
        all.put("net.runelite.client.plugins.microbot.anvilother.OtherScript", health(10));
        assertEquals(1_000, ClientQueuePorts.msSinceHeartbeat(PLUGIN, all));
        assertEquals(Long.MAX_VALUE, ClientQueuePorts.msSinceHeartbeat("x.y.NoScripts", all));
    }

    @Test public void liveBankCountOnlyAfterTheBankWasOpenedThisLogin() {
        Instant login = Instant.ofEpochMilli(5_000);
        assertFalse("never opened", ClientQueuePorts.bankLive(0, login, 0));
        assertFalse("opened before this login (restored snapshot)", ClientQueuePorts.bankLive(4_000, login, 3));
        assertFalse("opened, but no live snapshot arrived", ClientQueuePorts.bankLive(6_000, login, 0));
        assertTrue(ClientQueuePorts.bankLive(6_000, login, 1));
        assertFalse("not logged in yet", ClientQueuePorts.bankLive(6_000, null, 1));
    }

    @Test public void chooseWorldKeepsF2pAccountsOffMembersWorlds() {
        assertEquals(360, ClientQueuePorts.chooseWorld(Step.WorldChoice.RANDOM_MEMBERS, null, Membership.MEMBER, () -> 360, () -> 383));
        assertEquals(383, ClientQueuePorts.chooseWorld(Step.WorldChoice.RANDOM_MEMBERS, null, Membership.F2P, () -> 360, () -> 383));
        assertEquals(383, ClientQueuePorts.chooseWorld(Step.WorldChoice.RANDOM_F2P, null, Membership.MEMBER, () -> 360, () -> 383));
        assertEquals(330, ClientQueuePorts.chooseWorld(Step.WorldChoice.SPECIFIC, 330, Membership.UNKNOWN, () -> 360, () -> 383));
        assertEquals(-1, ClientQueuePorts.chooseWorld(Step.WorldChoice.PROFILE, null, Membership.MEMBER, () -> 360, () -> 383));
    }
}
