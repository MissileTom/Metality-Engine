import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

/** Compare ordered client block and block-light snapshots before scoring frames. */
public final class CheckWorldInputs {
    private static final Pattern BLOCK = Pattern.compile("Block\\{[a-z0-9_.-]+:[a-z0-9_./-]+\\}");
    private record Sample(String block, int light) {}

    private static Sample read(BufferedReader in, String pos) throws IOException {
        String line = in.readLine();
        if (line == null) throw new IOException("missing " + pos);
        String[] fields = line.split(",", -1);
        if (fields.length != 5 || !line.startsWith(pos + ",")) throw new IOException("expected " + pos);
        if (!BLOCK.matcher(fields[3]).matches()) throw new IOException("invalid block at " + pos);
        int light = Integer.parseInt(fields[4]);
        if (light < 0 || light > 15) throw new IOException("invalid light at " + pos);
        return new Sample(fields[3], light);
    }

    public static void main(String[] args) throws IOException {
        if (args.length < 8 || args.length % 2 != 0)
            throw new IllegalArgumentException("minX minY minZ maxX maxY maxZ iris.csv metal.csv [iris.csv metal.csv ...]");
        long[] bounds = new long[6];
        for (int i = 0; i < 6; i++) bounds[i] = Integer.parseInt(args[i]);
        for (int i = 0; i < 3; i++)
            if (bounds[i] > bounds[i + 3]) throw new IllegalArgumentException("empty volume");
        boolean different = false;
        for (int i = 6; i < args.length; i += 2) {
            long blocks = 0, lights = 0, samples = 0;
            try (var a = Files.newBufferedReader(Path.of(args[i]));
                 var b = Files.newBufferedReader(Path.of(args[i + 1]))) {
                for (var in : new BufferedReader[]{a, b})
                    if (!"x,y,z,block,light".equals(in.readLine())) throw new IOException("invalid header");
                for (long x = bounds[0]; x <= bounds[3]; x++)
                    for (long y = bounds[1]; y <= bounds[4]; y++)
                        for (long z = bounds[2]; z <= bounds[5]; z++) {
                            String pos = x + "," + y + "," + z;
                            Sample left = read(a, pos), right = read(b, pos);
                            if (!left.block.equals(right.block)) blocks++;
                            if (left.light != right.light) lights++;
                            samples++;
                        }
                if (a.readLine() != null || b.readLine() != null) throw new IOException("extra rows");
            }
            System.out.printf("pair=%d samples=%d block=%d light=%d%n", (i - 6) / 2 + 1, samples, blocks, lights);
            different |= blocks != 0 || lights != 0;
        }
        if (different) throw new IllegalStateException("World inputs differ");
    }
}
