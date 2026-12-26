import net.fabricmc.api.EnvType;
import net.fabricmc.loader.impl.launch.knot.Knot;

class Launch {
  public static void main(String[] args) throws Throwable {
    try {
      var knot = new Knot(EnvType.CLIENT);
      var cl = knot.init(new String[] {"--gameDir", "."});
      knot.addToClassPath(java.nio.file.Path.of("fixture").toAbsolutePath());
      cl.loadClass("Probe").getMethod("run").invoke(null);
      System.exit(0);
    } catch (Throwable e) {
      e.printStackTrace();
      System.exit(1);
    }
  }
}
