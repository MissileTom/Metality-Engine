import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.*;
import java.util.zip.*;

/**
 * Builds the Modrinth pack: java scripts/BuildModrinthPack.java <metality jar> <output .mrpack> [preset]
 * Checks a pack:            java scripts/BuildModrinthPack.java --unpack <.mrpack> <new empty folder>
 *
 * The pack holds only our jar and default settings. Every other file is an official download pinned in
 * packaging/modrinth/files.tsv. The same inputs always give the same bytes. A preset is a folder in
 * packaging/modrinth/presets whose settings files are added to the defaults, or replace the default with the same
 * name; the pack then has its own profile name.
 */
public final class BuildModrinthPack {
    static final Path ROOT = Path.of("").toAbsolutePath();

    record Pinned(String path, long size, String sha1, String sha512, String url) {}

    public static void main(String[] args) throws Exception {
        if (args.length == 3 && args[0].equals("--unpack")) unpack(Path.of(args[1]), Path.of(args[2]));
        else if (args.length == 2 || args.length == 3) build(Path.of(args[0]), Path.of(args[1]), args.length == 3 ? args[2] : "");
        else throw new IllegalArgumentException("Usage: <metality jar> <output .mrpack> [preset]  |  --unpack <.mrpack> <new folder>");
    }

    static void build(Path jar, Path output, String preset) throws Exception {
        Properties gradle = new Properties();
        try (Reader in = Files.newBufferedReader(ROOT.resolve("gradle.properties"))) { gradle.load(in); }
        String version = gradle.getProperty("mod_version"), minecraft = gradle.getProperty("minecraft_version");
        String expected = "metality-mc" + minecraft + "-" + version + ".jar";
        if (!jar.getFileName().toString().equals(expected)) throw new IOException("Expected " + expected + ", got " + jar.getFileName());

        List<Pinned> pinned = readPinned();
        String api = gradle.getProperty("fabric_api_version");
        if (pinned.stream().noneMatch(p -> p.path().equals("mods/fabric-api-" + api + ".jar")))
            throw new IOException("files.tsv does not pin the Fabric API the mod is built against: " + api);

        TreeMap<String, byte[]> entries = new TreeMap<>();
        entries.put("overrides/mods/" + expected, Files.readAllBytes(jar));
        entries.put("overrides/Metality-LICENSE.txt", Files.readAllBytes(ROOT.resolve("LICENSE")));
        entries.put("overrides/Metality-README.txt", Files.readAllBytes(ROOT.resolve("packaging/modrinth/README.txt")));
        // Defaults go through YOSBR, which only copies a file the player does not have yet.
        // Placing them directly would let the launcher replace the player's own settings on an update.
        Path defaults = ROOT.resolve("packaging/modrinth/defaults");
        addSettings(entries, defaults, false);
        // Without this file every player starts with the shader pack's own look instead of ours, and nothing reports it.
        Properties engine = new Properties();
        try (Reader in = Files.newBufferedReader(defaults.resolve("config/metality.properties"))) { engine.load(in); }
        String shaders = "shaderpacks/" + engine.getProperty("activeShaderPack") + ".txt";
        if (!entries.containsKey("overrides/config/yosbr/" + shaders)) throw new IOException("The default shader settings are missing: " + shaders);
        if (!preset.isEmpty()) {
            Path folder = ROOT.resolve("packaging/modrinth/presets").resolve(preset);
            if (!preset.matches("[a-z]+") || !Files.isDirectory(folder)) throw new IOException("No such preset: " + preset);
            addSettings(entries, folder, true);
            // The game only reads this exact name. With any other, the pack would silently be the normal one.
            String choices = "shaderpacks/" + engine.getProperty("activeShaderPack").replaceAll("[^A-Za-z0-9._-]", "_") + ".properties";
            if (!entries.containsKey("overrides/config/yosbr/" + choices)) throw new IOException("The preset has no " + choices);
        }
        String profile = preset.isEmpty() ? "Metality Unbound" : "Metality Unbound " + preset.substring(0, 1).toUpperCase(Locale.ROOT) + preset.substring(1);
        String ignored = git("ls-files", "--others", "--ignored", "--exclude-standard", "--", "packaging");
        if (!ignored.isEmpty()) throw new IOException("Git ignores these pack files, so other checkouts would not have them:\n" + ignored);
        Files.createDirectories(output.toAbsolutePath().getParent());
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(output))) {
            put(zip, "modrinth.index.json", index(profile, version, minecraft, gradle.getProperty("loader_version"), pinned).getBytes(StandardCharsets.UTF_8));
            for (var entry : entries.entrySet()) put(zip, entry.getKey(), entry.getValue());
        }
        String commit = git("rev-parse", "HEAD") + (git("status", "--porcelain").isEmpty() ? "" : " plus uncommitted changes");
        String record = "commit  " + commit + "\n"
                + hash("SHA-256", Files.readAllBytes(jar)) + "  " + expected + "\n"
                + hash("SHA-256", Files.readAllBytes(output)) + "  " + output.getFileName() + "\n";
        Files.writeString(Path.of(output + ".sha256.txt"), record);
        System.out.print(record);
    }

    /** Adds a folder of settings files. Only a preset may replace a file that is already there. */
    static void addSettings(Map<String, byte[]> entries, Path folder, boolean replace) throws IOException {
        try (var files = Files.walk(folder)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                String name = folder.relativize(file).toString();
                if (name.endsWith(".DS_Store")) continue;
                if (!name.matches(".*\\.(txt|json|properties|toml)")) throw new IOException("Only settings files belong here: " + file);
                if (entries.put("overrides/config/yosbr/" + name, Files.readAllBytes(file)) != null && !replace) throw new IOException("Set twice: " + name);
            }
        }
    }

    /** Kept beside the pack instead of inside it, so rebuilding the same files always gives the same pack. */
    static String git(String... args) throws Exception {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        Process process = new ProcessBuilder(command).directory(ROOT.toFile()).redirectErrorStream(true).start();
        String text = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
        if (process.waitFor() != 0) throw new IOException("git failed: " + text);
        return text;
    }

    /** Installs a pack the way the format specifies, refusing anything whose size or hash differs. */
    static void unpack(Path pack, Path game) throws Exception {
        Files.createDirectories(game);
        try (var existing = Files.list(game)) {
            if (existing.findAny().isPresent()) throw new IOException("Choose an empty folder: " + game);
        }
        try (ZipFile zip = new ZipFile(pack.toFile())) {
            String index = new String(read(zip, "modrinth.index.json"), StandardCharsets.UTF_8);
            // The pack must agree with the reviewed pins, and it must list nothing else.
            List<Pinned> pinned = readPinned();
            if (index.split("\"downloads\"", -1).length - 1 != pinned.size()) throw new IOException("Unexpected file count in the index");
            HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
            for (Pinned file : pinned) {
                if (!index.contains(entry(file))) throw new IOException("The index does not match files.tsv for " + file.path());
                var response = client.send(HttpRequest.newBuilder(URI.create(file.url())).build(), HttpResponse.BodyHandlers.ofByteArray());
                byte[] body = response.body();
                if (response.statusCode() != 200 || body.length != file.size() || !hash("SHA-1", body).equals(file.sha1())
                        || !hash("SHA-512", body).equals(file.sha512())) throw new IOException("Download failed its check: " + file.path());
                write(game, file.path(), body);
                System.out.println("verified  " + file.path());
            }
            for (var entry : Collections.list(zip.entries())) {
                String name = entry.getName();
                if (name.equals("modrinth.index.json")) continue;
                if (!name.startsWith("overrides/")) throw new IOException("Unexpected entry " + name);
                write(game, name.substring("overrides/".length()), read(zip, name));
                System.out.println("override  " + name.substring("overrides/".length()));
            }
        }
    }

    static List<Pinned> readPinned() throws IOException {
        List<Pinned> result = new ArrayList<>();
        for (String line : Files.readAllLines(ROOT.resolve("packaging/modrinth/files.tsv"))) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] cell = line.split("\t");
            if (cell.length != 5 || !cell[4].startsWith("https://cdn.modrinth.com/")) throw new IOException("Bad row in files.tsv: " + line);
            result.add(new Pinned(cell[0], Long.parseLong(cell[1]), cell[2], cell[3], cell[4]));
        }
        return result;
    }

    static String index(String profile, String version, String minecraft, String loader, List<Pinned> pinned) {
        StringJoiner files = new StringJoiner(",\n");
        pinned.forEach(file -> files.add(entry(file)));
        return """
                {
                  "formatVersion": 1,
                  "game": "minecraft",
                  "versionId": "%s",
                  "name": "%s",
                  "summary": "Native Metal rendering for Apple Silicon. Shaders: Complementary Unbound by EminGT with Euphoria Patches by SpacEagle17, downloaded from Modrinth.",
                  "dependencies": {"minecraft": "%s", "fabric-loader": "%s"},
                  "files": [
                %s
                  ]
                }
                """.formatted(version, profile, minecraft, loader, files);
    }

    static String entry(Pinned f) {
        return """
                    {"path": "%s", "hashes": {"sha1": "%s", "sha512": "%s"}, "env": {"client": "required", "server": "unsupported"}, "downloads": ["%s"], "fileSize": %d}"""
                .formatted(f.path(), f.sha1(), f.sha512(), f.url(), f.size());
    }

    /** Stored rather than compressed, with a fixed date, so the bytes do not depend on the machine. */
    static void put(ZipOutputStream zip, String name, byte[] data) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        CRC32 crc = new CRC32();
        crc.update(data);
        entry.setMethod(ZipEntry.STORED);
        entry.setSize(data.length);
        entry.setCrc(crc.getValue());
        entry.setTimeLocal(LocalDateTime.of(2026, 1, 1, 0, 0));
        zip.putNextEntry(entry);
        zip.write(data);
        zip.closeEntry();
    }

    static byte[] read(ZipFile zip, String name) throws IOException {
        ZipEntry entry = zip.getEntry(name);
        if (entry == null) throw new IOException("Missing " + name);
        try (InputStream in = zip.getInputStream(entry)) { return in.readAllBytes(); }
    }

    static void write(Path game, String name, byte[] data) throws IOException {
        Path target = game.resolve(name).normalize();
        if (!target.startsWith(game)) throw new IOException("Unsafe path " + name);
        Files.createDirectories(target.getParent());
        Files.write(target, data);
    }

    static String hash(String algorithm, byte[] data) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance(algorithm).digest(data));
    }
}
