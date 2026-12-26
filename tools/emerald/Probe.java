import dev.twinly.TwinlyConfig;
import dev.twinly.session.*;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.reflect.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.*;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.*;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.*;
import ssws.artmatica.client.*;

/** Headless Fabric regression. Real packet hooks, synthetic world and players, no server. */
public class Probe {
  static Field field(Class<?> type, String name) throws Exception {
    while (type != null)
      try {
        var f = type.getDeclaredField(name);
        f.setAccessible(true);
        return f;
      } catch (NoSuchFieldException e) {
        type = type.getSuperclass();
      }
    throw new NoSuchFieldException(name);
  }

  static void set(Object owner, String name, Object value) throws Exception {
    if (owner instanceof Class<?> t) field(t, name).set(null, value);
    else field(owner.getClass(), name).set(owner, value);
  }

  static <T> T mock(Class<T> c) throws Exception {
    return c.cast(
        ((sun.misc.Unsafe) field(sun.misc.Unsafe.class, "theUnsafe").get(null))
            .allocateInstance(c));
  }

  public static void run() throws Exception {
    net.minecraft.SharedConstants.tryDetectVersion();
    net.minecraft.server.Bootstrap.bootStrap();
    Connection a = new Connection(PacketFlow.CLIENTBOUND),
        b = new Connection(PacketFlow.CLIENTBOUND);
    var main = new EmbeddedChannel();
    var other = new EmbeddedChannel();
    set(a, "channel", main);
    set(b, "channel", other);
    Minecraft mc = mock(Minecraft.class);
    set(Minecraft.class, "instance", mc);
    set(mc, "gameThread", Thread.currentThread());
    LocalPlayer p = mock(LocalPlayer.class);
    var level = mock(ClientLevel.class);
    ClientPacketListener listener = mock(ClientPacketListener.class);
    set(listener, "connection", a);
    set(p, "connection", listener);
    set(p, "level", level);
    mc.player = p;
    mc.level = level;
    Session s = mock(Session.class);
    s.connection = a;
    set(SessionManager.class, "active", s);
    if (!net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("artmatica")) {
      a.send(ServerboundClientTickEndPacket.INSTANCE);
      System.out.println("Without Artmatica OK");
      return;
    }
    set(p, "vehicle", mock(net.minecraft.world.entity.decoration.ArmorStand.class));
    new ArtmaticaClient().onInitializeClient();
    ArtmaticaClient.loadedPatterns = java.util.List.of(mock(Pattern.class));
    set(OverlayRenderer.class, "cachedSignPos", BlockPos.ZERO);
    set(OverlayRenderer.class, "cachedFacing", Direction.NORTH);
    var view = (PassivePaintView) field(ArtmaticaAccurateTargetMode.class, "paintView").get(null);
    int off = OverlayRenderer.cursorYawOffset(Direction.NORTH);
    float yaw = -179, pitch = -36;
    var cell = ArtmapCursorTarget.resolve(yaw, pitch, off);
    if (cell == null) throw new AssertionError("invalid test cell");
    Field[] flags =
        java.util.Arrays.stream(TwinlyConfig.class.getFields())
            .filter(f -> f.getName().startsWith("experimental") && f.getType() == boolean.class)
            .toArray(Field[]::new);
    if (flags.length != 9) throw new AssertionError("update the experiment matrix");
    Session background = mock(Session.class);
    background.connection = b;
    LocalPlayer idle = mock(LocalPlayer.class);
    for (int mask = -1; mask < 512; mask++) {
      for (int bit = 0; bit < flags.length; bit++)
        flags[bit].setBoolean(TwinlyConfig.get(), mask >= 0 && (mask & (1 << bit)) != 0);
      var first = new ServerboundMovePlayerPacket.Rot(yaw, pitch - 1, true, false);
      var second = new ServerboundMovePlayerPacket.Rot(yaw, pitch, true, false);
      a.send(first);
      if (mask >= 0) {
        set(SessionManager.class, "current", background);
        mc.player = idle;
        try {
          b.send(ServerboundClientTickEndPacket.INSTANCE);
        } finally {
          mc.player = p;
          set(SessionManager.class, "current", null);
        }
        if (other.readOutbound() != ServerboundClientTickEndPacket.INSTANCE)
          throw new AssertionError("lost background tick");
      }
      a.send(second);
      if (main.readOutbound() != first
          || main.readOutbound() != second
          || main.readOutbound() != null
          || other.readOutbound() != null) throw new AssertionError("misrouted packet");
      if (!view.ready(yaw, pitch, cell.x(), cell.y()))
        throw new AssertionError("mask=" + mask + " " + view.diagnostic());
      if (mask == -1) System.out.println("single account OK");
    }
    System.out.println("512 background configurations OK");
    b.send(new ServerboundMovePlayerPacket.Rot(0, 70, true, false));
    if (!view.ready(yaw, pitch, cell.x(), cell.y())) throw new AssertionError("foreign rotation");
    set(CanvasKit.class, "chat", false);
    if (!Power.manual()) set(AutoPainting.class, "running", true);
    dev.twinly.compat.ModCompat.beforeSwitch(s, mock(Session.class));
    if (AutoPainting.isRunning() || OverlayRenderer.getCanvasSignPos() != null)
      throw new AssertionError("swap cleanup");
    System.out.println("switch cleanup OK");
    set(OverlayRenderer.class, "cachedSignPos", BlockPos.ZERO);
    set(OverlayRenderer.class, "cachedFacing", Direction.NORTH);
    a.send(new ServerboundMovePlayerPacket.Rot(yaw, pitch - 1, true, false));
    a.send(new ServerboundMovePlayerPacket.Rot(yaw, pitch, true, false));
    if (!view.ready(yaw, pitch, cell.x(), cell.y())) throw new AssertionError("reacquire");
    System.out.println("cursor reacquisition OK");
  }
}
