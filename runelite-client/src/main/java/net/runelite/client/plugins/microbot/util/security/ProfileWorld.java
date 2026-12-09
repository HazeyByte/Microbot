package net.runelite.client.plugins.microbot.util.security;

import java.util.function.IntPredicate;
import java.util.function.IntSupplier;
import java.util.function.IntUnaryOperator;
import net.runelite.client.config.ConfigProfile;

/**
 * Picks the login world so it fits the account: a free-to-play account is never sent to a members world
 * (that fails with login screen 34 on every try). Pure: the world list and random pickers are passed in.
 */
public final class ProfileWorld {
    public enum Membership { MEMBER, F2P, UNKNOWN }

    private ProfileWorld() {
    }

    /** From what {@link MembershipRecorder} saved at the last login; UNKNOWN when it never read this account. */
    public static Membership membership(ConfigProfile profile, long now) {
        if (profile == null || (profile.getMemberExpireDaysTimeStemp() == 0 && !profile.isMember())) {
            return Membership.UNKNOWN;
        }
        return MembershipRecorder.isMember(profile, now) ? Membership.MEMBER : Membership.F2P;
    }

    /**
     * @param selectedWorld   the profile's choice: a world id, -1 random members, -2 random F2P, or null
     * @param requestedWorld  the caller's world, or {@code <= 0} for none
     * @param keepLaunchWorld seasonal, beta, PvP or custom jav_config launches are deliberate: nothing is substituted
     * @param randomF2pNear   a random F2P world, in the same region as the given world when there is one
     */
    public static int choose(Membership membership, Integer selectedWorld, int requestedWorld, int currentWorld,
                             boolean keepLaunchWorld, IntPredicate isMembersWorld, IntSupplier randomMembers,
                             IntUnaryOperator randomF2pNear) {
        boolean f2p = membership == Membership.F2P;
        if (keepLaunchWorld) {
            return requestedWorld > 0 ? requestedWorld : currentWorld;
        }
        if (requestedWorld > 0) {
            return f2p && isMembersWorld.test(requestedWorld) ? randomF2pNear.applyAsInt(requestedWorld) : requestedWorld;
        }
        if (selectedWorld != null) {
            if (selectedWorld == -1) {
                return f2p ? randomF2pNear.applyAsInt(currentWorld) : randomMembers.getAsInt();
            }
            if (selectedWorld == -2) {
                return randomF2pNear.applyAsInt(currentWorld);
            }
            if (selectedWorld > 0) {
                return f2p && isMembersWorld.test(selectedWorld) ? randomF2pNear.applyAsInt(selectedWorld) : selectedWorld;
            }
        }
        // shortcut: UNKNOWN stays where it is; a members world refusal (index 34) records F2P for the next try
        boolean currentMembers = isMembersWorld.test(currentWorld);
        if (membership == Membership.MEMBER && !currentMembers) {
            return randomMembers.getAsInt();
        }
        if (f2p && currentMembers) {
            return randomF2pNear.applyAsInt(currentWorld);
        }
        return currentWorld;
    }

    /** In-game hops: a known F2P account is refused members worlds instead of being swapped (the caller named the world). */
    public static boolean hopAllowed(Membership membership, boolean targetIsMembers) {
        return !(membership == Membership.F2P && targetIsMembers);
    }
}
