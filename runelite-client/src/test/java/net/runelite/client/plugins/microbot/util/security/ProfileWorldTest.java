package net.runelite.client.plugins.microbot.util.security;

import java.util.function.IntPredicate;
import java.util.function.IntSupplier;
import java.util.function.IntUnaryOperator;
import net.runelite.client.config.ConfigProfile;
import org.junit.Test;
import static net.runelite.client.plugins.microbot.util.security.ProfileWorld.Membership.*;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class ProfileWorldTest {
    private static final long DAY = 86_400_000L;
    private static final long NOW = 100 * DAY;
    // 301-399 F2P-ish test convention: even ids are members
    private static final IntPredicate MEMBERS = id -> id % 2 == 0;
    private static final IntSupplier RANDOM_MEMBERS = () -> 360;
    private static final IntUnaryOperator RANDOM_F2P_NEAR = near -> 383;

    private static int choose(ProfileWorld.Membership m, Integer selected, int requested, int current, boolean keepLaunch) {
        return ProfileWorld.choose(m, selected, requested, current, keepLaunch, MEMBERS, RANDOM_MEMBERS, RANDOM_F2P_NEAR);
    }

    @Test public void memberRequestedWorldsKept() {
        assertEquals(302, choose(MEMBER, null, 302, 301, false));
        assertEquals(301, choose(MEMBER, null, 301, 302, false));
    }

    @Test public void f2pRequestedMembersWorldSwappedToF2p() {
        assertEquals(383, choose(F2P, null, 302, 301, false));
        assertEquals(301, choose(F2P, null, 301, 302, false));
    }

    @Test public void unknownMembershipKeepsRequestedWorld() {
        assertEquals(302, choose(UNKNOWN, null, 302, 301, false));
    }

    @Test public void noRequestUsesSelectedWorld() {
        assertEquals(330, choose(MEMBER, 330, -1, 301, false));
        assertEquals(360, choose(MEMBER, -1, -1, 301, false));
        assertEquals(383, choose(MEMBER, -2, -1, 302, false));
    }

    @Test public void f2pProfileNeverGetsAMembersSelection() {
        assertEquals(383, choose(F2P, -1, -1, 301, false));
        assertEquals(383, choose(F2P, 330, -1, 301, false));
        assertEquals(331, choose(F2P, 331, -1, 302, false));
    }

    @Test public void noSelectionStaysOnAFittingCurrentWorld() {
        assertEquals(302, choose(MEMBER, null, -1, 302, false));
        assertEquals(301, choose(F2P, null, -1, 301, false));
        assertEquals(302, choose(UNKNOWN, null, -1, 302, false));
    }

    @Test public void noSelectionMovesOffAnUnfittingCurrentWorld() {
        assertEquals(383, choose(F2P, null, -1, 302, false));
        assertEquals(360, choose(MEMBER, null, -1, 301, false));
    }

    @Test public void launchContextIsNeverSubstituted() {
        // seasonal, beta, PvP or custom jav_config: whatever the caller or the launch chose stands
        assertEquals(302, choose(F2P, null, 302, 301, true));
        assertEquals(302, choose(F2P, -1, -1, 302, true));
    }

    @Test public void membershipFromSavedReading() {
        assertEquals(UNKNOWN, ProfileWorld.membership(profile(false, 0, 0), NOW));
        assertEquals(UNKNOWN, ProfileWorld.membership(null, NOW));
        assertEquals(MEMBER, ProfileWorld.membership(profile(true, 30, NOW - DAY), NOW));
        assertEquals(F2P, ProfileWorld.membership(profile(true, 10, NOW - 11 * DAY), NOW)); // ran out since
        assertEquals(MEMBER, ProfileWorld.membership(profile(true, 0, NOW - DAY), NOW)); // member varc, 0 credit days
        assertEquals(F2P, ProfileWorld.membership(profile(false, 0, NOW - DAY), NOW));
    }

    @Test public void hopsToMembersWorldsRefusedOnlyForKnownF2p() {
        assertFalse(ProfileWorld.hopAllowed(F2P, true));
        assertTrue(ProfileWorld.hopAllowed(F2P, false));
        assertTrue(ProfileWorld.hopAllowed(MEMBER, true));
        assertTrue(ProfileWorld.hopAllowed(UNKNOWN, true));
    }

    static ConfigProfile profile(boolean member, long days, long readAt) {
        ConfigProfile profile = mock(ConfigProfile.class);
        when(profile.isMember()).thenReturn(member);
        when(profile.getMemberExpireDays()).thenReturn(days);
        when(profile.getMemberExpireDaysTimeStemp()).thenReturn(readAt);
        return profile;
    }
}
