package net.runelite.client.plugins.microbot.util.mouse;

import java.awt.Rectangle;
import java.util.Optional;
import java.util.concurrent.Callable;
import net.runelite.api.Client;
import net.runelite.api.Point;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.util.mouse.naturalmouse.NaturalMouse;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class VirtualMouseRetargetTest {

    private static final Rectangle CHATBOX = new Rectangle(0, 600, 520, 200);

    private MockedStatic<Microbot> microbot;
    private NaturalMouse savedNaturalMouse;
    private NaturalMouse naturalMouse;
    private Mouse mouse;

    @Before
    public void setUp() {
        Client client = mock(Client.class);
        when(client.getViewportWidth()).thenReturn(1280);
        when(client.getViewportHeight()).thenReturn(800);
        when(client.getCanvasWidth()).thenReturn(1280);
        when(client.getCanvasHeight()).thenReturn(800);
        Widget chat = mock(Widget.class);
        when(chat.getBounds()).thenReturn(CHATBOX);
        when(client.getWidget(InterfaceID.ToplevelOsrsStretch.CHAT_CONTAINER)).thenReturn(chat);

        ClientThread clientThread = mock(ClientThread.class);
        when(clientThread.runOnClientThreadOptional(any())).thenAnswer(inv -> Optional.ofNullable(((Callable<?>) inv.getArgument(0)).call()));

        mouse = mock(Mouse.class);
        microbot = Mockito.mockStatic(Microbot.class);
        microbot.when(Microbot::getClient).thenReturn(client);
        microbot.when(Microbot::getClientThread).thenReturn(clientThread);
        microbot.when(Microbot::getMouse).thenReturn(mouse);

        savedNaturalMouse = Microbot.naturalMouse;
        naturalMouse = mock(NaturalMouse.class);
        Microbot.naturalMouse = naturalMouse;
    }

    @After
    public void tearDown() {
        Microbot.naturalMouse = savedNaturalMouse;
        microbot.close();
    }

    private void mouseAt(int x, int y) {
        when(mouse.getMousePosition()).thenReturn(new java.awt.Point(x, y));
        when(mouse.getLastClick()).thenReturn(new Point(x, y));
    }

    @Test
    public void aMovedObjectIsRetargetedAboveTheChatboxNotOntoIt() {
        mouseAt(250, 300);
        Point current = new Point(250, 300);
        Rectangle trapdoor = new Rectangle(200, 560, 100, 100);

        for (int i = 0; i < 200; i++) {
            Point target = VirtualMouse.retarget(trapdoor, current);

            assertFalse(CHATBOX.contains(target.getX(), target.getY()));
            assertTrue(target.getY() <= CHATBOX.y - 4);
            assertTrue(target.getX() >= trapdoor.x && target.getX() <= trapdoor.x + trapdoor.width);
            assertTrue(target.getY() >= trapdoor.y);
        }
        verify(naturalMouse, Mockito.atLeastOnce()).moveTo(anyInt(), anyInt());
    }

    @Test
    public void theMouseOverTheChatboxIsRetargetedEvenInsideTheClickbox() {
        mouseAt(250, 650);
        Point current = new Point(250, 650);

        Point target = VirtualMouse.retarget(new Rectangle(200, 560, 100, 100), current);

        assertFalse(CHATBOX.contains(target.getX(), target.getY()));
    }

    @Test
    public void keepsTheCurrentPointWhenTheObjectIsFullyBehindTheChatbox() {
        mouseAt(250, 300);
        Point current = new Point(250, 300);

        assertSame(current, VirtualMouse.retarget(new Rectangle(100, 650, 60, 40), current));
        verify(naturalMouse, never()).moveTo(anyInt(), anyInt());
    }

    @Test
    public void keepsTheCurrentPointWhenTheMouseIsAlreadyInTheClearArea() {
        mouseAt(250, 580);
        Point current = new Point(250, 580);

        assertSame(current, VirtualMouse.retarget(new Rectangle(200, 560, 100, 100), current));
        verify(naturalMouse, never()).moveTo(anyInt(), anyInt());
    }

    // Ground tiles slide under the pointer while the player runs: the camera follows the player, so the
    // pixel chosen before the mouse moved is on another tile by the time it arrives.

    @Test
    public void walkClickKeepsItsPointWhenTheTileHasNotMoved() {
        Point aimed = new Point(400, 300);
        assertSame(aimed, VirtualMouse.reaimedWalkPoint(aimed, new Point(401, 301)));
    }

    @Test
    public void walkClickFollowsATileThatMoved() {
        Point live = new Point(430, 310);
        assertSame(live, VirtualMouse.reaimedWalkPoint(new Point(400, 300), live));
    }

    @Test
    public void walkClickKeepsItsPointWhenTheTileLeftTheScreen() {
        Point aimed = new Point(400, 300);
        assertSame(aimed, VirtualMouse.reaimedWalkPoint(aimed, null));
    }

    @Test
    public void reaimMovesTheMouseAndTheMenuEntryToTheTile() {
        net.runelite.api.coords.WorldPoint tile = new net.runelite.api.coords.WorldPoint(3212, 3424, 0);
        net.runelite.client.plugins.microbot.util.menu.NewMenuEntry entry =
                new net.runelite.client.plugins.microbot.util.menu.NewMenuEntry()
                        .param0(400).param1(300).walkAim(tile, wp -> new Point(430, 310));

        Point result = VirtualMouse.reaimWalk(entry, new Point(400, 300));

        org.junit.Assert.assertEquals(new Point(430, 310), result);
        org.junit.Assert.assertEquals(430, entry.getParam0());
        org.junit.Assert.assertEquals(310, entry.getParam1());
        verify(naturalMouse).moveTo(430, 310);
    }

    @Test
    public void reaimLeavesAnEntryWithNoTileAlone() {
        net.runelite.client.plugins.microbot.util.menu.NewMenuEntry entry =
                new net.runelite.client.plugins.microbot.util.menu.NewMenuEntry().param0(400).param1(300);
        Point aimed = new Point(400, 300);

        assertSame(aimed, VirtualMouse.reaimWalk(entry, aimed));
        verify(naturalMouse, never()).moveTo(anyInt(), anyInt());
    }

    @Test
    public void everyEntryClickReAimsItsWalkTile() throws java.io.IOException {
        boolean[] called = {false};
        try (java.io.InputStream in = VirtualMouse.class.getResourceAsStream("VirtualMouse.class")) {
            new org.objectweb.asm.ClassReader(in.readAllBytes()).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                @Override
                public org.objectweb.asm.MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                    return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                        @Override
                        public void visitMethodInsn(int opcode, String owner, String method, String desc, boolean itf) {
                            called[0] |= "reaimWalk".equals(method);
                        }
                    };
                }
            }, 0);
        }
        assertTrue("click must re-aim a walk tile after the mouse moves", called[0]);
    }
}
