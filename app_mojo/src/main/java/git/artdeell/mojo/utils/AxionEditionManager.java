package git.artdeell.mojo.utils;

import android.content.Context;
import android.util.Log;

import git.artdeell.mojo.Tools;
import git.artdeell.mojo.instances.Instance;
import git.artdeell.mojo.instances.Instances;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Maintains the bundled Axion Edition overlay for supported Minecraft instances. */
public final class AxionEditionManager {
    private static final String TAG = "AxionEdition";
    private static final String ASSET_NAME = "AxionEdition.zip";
    private static final String PACK_FILE_NAME = "AxionEdition.zip";
    private static final String PACK_ID = "file/AxionEdition.zip";

    // Accept 26.1–26.4, optionally followed by a loader/build suffix.
    // Reject 1.26.2 and 26.5.
    private static final Pattern VERSION_PATTERN =
            Pattern.compile("^(?:[A-Za-z][A-Za-z0-9_-]*[-_])?26\\.([1-4])(?:[-+][A-Za-z0-9._-]*)?$");

    private AxionEditionManager() {}

    /**
     * Check every configured instance on startup. Independent instances get their own copy and
     * options.txt update. Shared-data instances point to one common game directory, so install
     * the shared copy if any shared instance supports it; selected-instance compatibility is
     * applied again immediately before each launch.
     */
    public static void applyToAllKnownInstances(Context context) {
        try {
            boolean sharedDirectoryNeedsPack = false;
            for (Instance instance : Instances.loadAllInstances()) {
                if (instance == null) continue;
                if (instance.sharedData) {
                    if (isSupportedVersion(instance.versionId)) {
                        sharedDirectoryNeedsPack = true;
                    }
                } else {
                    applyToInstance(context, instance, instance.versionId);
                }
            }
            if (sharedDirectoryNeedsPack) {
                ensurePackInstalled(context, Instances.SHARED_DATA_DIRECTORY);
            }
        } catch (Exception e) {
            Log.e(TAG, "Could not scan all instances for Axion Edition", e);
        }
    }

    /** Apply or remove the overlay for the instance that is about to launch. */
    public static void applyToInstance(Context context, Instance instance, String versionId) {
        if (instance == null) {
            Log.w(TAG, "No selected instance; skipping Axion Edition");
            return;
        }

        File gameDirectory = instance.getGameDirectory();
        File optionsFile = new File(gameDirectory, "options.txt");

        if (!isSupportedVersion(versionId)) {
            try {
                updatePackSelection(optionsFile, false);
            } catch (IOException e) {
                Log.e(TAG, "Could not disable Axion Edition for unsupported version " + versionId, e);
            }
            return;
        }

        try {
            ensurePackInstalled(context, gameDirectory);
            updatePackSelection(optionsFile, true);
            Log.i(TAG, "Axion Edition installed and enabled for " + versionId
                    + " in " + gameDirectory.getAbsolutePath());
        } catch (Exception e) {
            // A pack installation problem must not prevent the normal Minecraft launch.
            Log.e(TAG, "Failed to install or enable Axion Edition for " + versionId, e);
        }
    }

    public static boolean isSupportedVersion(String versionId) {
        if (versionId == null) return false;
        Matcher matcher = VERSION_PATTERN.matcher(versionId.trim());
        return matcher.find();
    }

    private static void ensurePackInstalled(Context context, File gameDirectory) throws IOException {
        if (gameDirectory == null) throw new IOException("Game directory is unavailable");

        File resourcePacks = new File(gameDirectory, "resourcepacks");
        if (!resourcePacks.exists() && !resourcePacks.mkdirs()) {
            throw new IOException("Could not create resourcepacks directory: " + resourcePacks);
        }
        if (!resourcePacks.isDirectory()) {
            throw new IOException("Resource packs path is not a directory: " + resourcePacks);
        }

        File packFile = new File(resourcePacks, PACK_FILE_NAME);
        // Refresh from the launcher's private asset on every supported launch. This repairs
        // deletion, corruption, and replacement of the user-visible copy.
        Tools.copyAssetFile(context.getAssets(), ASSET_NAME, packFile, true);
        if (!isValidPack(packFile)) {
            if (packFile.exists()) packFile.delete();
            throw new IOException("Bundled Axion Edition archive is missing required pack files");
        }
    }

    private static boolean isValidPack(File packFile) {
        if (!packFile.isFile() || packFile.length() == 0) return false;
        try (ZipFile zip = new ZipFile(packFile)) {
            ZipEntry metadata = zip.getEntry("pack.mcmeta");
            ZipEntry edition = zip.getEntry("assets/minecraft/textures/gui/title/edition.png");
            return metadata != null && edition != null
                    && metadata.getSize() > 0 && edition.getSize() > 0;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Minecraft applies later enabled packs over earlier ones. Keep Axion Edition last so its
     * edition.png overrides vanilla and other packs, while preserving unrelated selected packs.
     */
    private static void updatePackSelection(File optionsFile, boolean enable) throws IOException {
        if (!enable && !optionsFile.isFile()) return;

        List<String> lines = new ArrayList<>();
        if (optionsFile.isFile()) {
            try (BufferedReader reader = new BufferedReader(new FileReader(optionsFile))) {
                String line;
                while ((line = reader.readLine()) != null) lines.add(line);
            }
        }

        boolean resourcePacksFound = false;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.startsWith("resourcePacks:")) {
                if (resourcePacksFound) {
                    lines.remove(i--);
                    continue;
                }
                resourcePacksFound = true;
                Set<String> packs = parsePackList(line.substring("resourcePacks:".length()));
                packs.remove(PACK_ID);
                if (enable) packs.add(PACK_ID);
                lines.set(i, "resourcePacks:" + formatPackList(packs));
            } else if (line.startsWith("incompatibleResourcePacks:")) {
                Set<String> incompatible =
                        parsePackList(line.substring("incompatibleResourcePacks:".length()));
                if (incompatible.remove(PACK_ID)) {
                    lines.set(i, "incompatibleResourcePacks:" + formatPackList(incompatible));
                }
            }
        }

        if (enable && !resourcePacksFound) {
            Set<String> packs = new LinkedHashSet<>();
            packs.add(PACK_ID);
            lines.add("resourcePacks:" + formatPackList(packs));
        }

        File parent = optionsFile.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Could not create game directory for options.txt");
        }
        try (FileWriter writer = new FileWriter(optionsFile, false)) {
            for (String line : lines) {
                writer.write(line);
                writer.write('\n');
            }
        }
    }

    private static Set<String> parsePackList(String value) {
        Set<String> packs = new LinkedHashSet<>();
        String normalized = value.trim();
        if (normalized.startsWith("[") && normalized.endsWith("]")) {
            normalized = normalized.substring(1, normalized.length() - 1);
        }

        StringBuilder token = new StringBuilder();
        boolean quoted = false;
        boolean escaped = false;
        List<String> values = new ArrayList<>();
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            if (escaped) {
                token.append(c);
                escaped = false;
            } else if (c == '\\' && quoted) {
                escaped = true;
            } else if (c == '"') {
                quoted = !quoted;
            } else if (c == ',' && !quoted) {
                values.add(token.toString().trim());
                token.setLength(0);
            } else {
                token.append(c);
            }
        }
        if (token.length() > 0) values.add(token.toString().trim());
        for (String item : values) {
            if (!item.isEmpty()) packs.add(item);
        }
        return packs;
    }

    private static String formatPackList(Set<String> packs) {
        StringBuilder result = new StringBuilder("[");
        boolean first = true;
        for (String pack : packs) {
            if (!first) result.append(',');
            result.append('"').append(pack.replace("\\", "\\\\").replace("\"", "\\\"")).append('"');
            first = false;
        }
        return result.append(']').toString();
    }
}
