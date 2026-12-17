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

/** Manages the Axion Edition resource pack for supported Minecraft instances. */
public final class AxionEditionManager {
    private static final String TAG = "AxionEdition";
    private static final String ASSET_NAME = "AxionEdition.zip";
    private static final String PACK_FILE_NAME = "AxionEdition.zip";
    private static final String PACK_ID = "file/AxionEdition.zip";
    private static final Pattern VERSION_PATTERN =
            Pattern.compile("(?:^|[^0-9])(\\d+)\\.(\\d+)(?:[.-]|$)");

    private AxionEditionManager() {}

    /** Scan independent instance directories on launcher startup. Shared data is handled at launch. */
    public static void applyToAllKnownInstances(Context context) {
        try {
            for (Instance instance : Instances.loadAllInstances()) {
                if (!instance.sharedData) {
                    applyToInstance(context, instance, instance.versionId);
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Could not scan instances for Axion Edition", e);
        }
    }

    /** Apply immediately before launch, including for shared-data instances. */
    public static void applyToInstance(Context context, Instance instance, String versionId) {
        if (instance == null) return;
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
            File resourcePacks = new File(gameDirectory, "resourcepacks");
            if (!resourcePacks.exists() && !resourcePacks.mkdirs()) {
                throw new IOException("Could not create resourcepacks directory");
            }

            File packFile = new File(resourcePacks, PACK_FILE_NAME);
            if (!isValidPack(packFile)) {
                if (packFile.exists() && !packFile.delete()) {
                    throw new IOException("Could not replace invalid Axion Edition pack");
                }
                Tools.copyAssetFile(context.getAssets(), ASSET_NAME, packFile, true);
            }

            updatePackSelection(optionsFile, true);
        } catch (Exception e) {
            // A pack installation problem must not prevent Minecraft from launching.
            Log.e(TAG, "Failed to apply Axion Edition to " + versionId, e);
        }
    }

    private static boolean isSupportedVersion(String versionId) {
        if (versionId == null) return false;
        Matcher matcher = VERSION_PATTERN.matcher(versionId);
        if (!matcher.find()) return false;
        try {
            int major = Integer.parseInt(matcher.group(1));
            int minor = Integer.parseInt(matcher.group(2));
            // The supplied pack currently declares min_format 84 (26.1)
            // and max_format 104 (26.4).
            return major == 26 && minor >= 1 && minor <= 4;
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    private static boolean isValidPack(File packFile) {
        if (!packFile.isFile()) return false;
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
     * Preserve every other selected pack. Minecraft applies later entries over earlier ones,
     * so Axion Edition is kept at the end of the enabled list for highest priority.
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

        Set<String> enabledPacks = new LinkedHashSet<>();
        boolean foundResourcePacks = false;
        boolean changed = false;

        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (!line.startsWith("resourcePacks:")) continue;

            foundResourcePacks = true;
            String value = line.substring("resourcePacks:".length()).trim();
            value = value.replace("[", "").replace("]", "");
            for (String item : value.split(",")) {
                String id = item.trim();
                if (id.length() >= 2 && id.startsWith("\"") && id.endsWith("\"")) {
                    id = id.substring(1, id.length() - 1);
                }
                if (!id.isEmpty() && !PACK_ID.equals(id)) enabledPacks.add(id);
            }

            if (enable) enabledPacks.add(PACK_ID);
            String replacement = "resourcePacks:" + formatPackList(enabledPacks);
            changed = !replacement.equals(line);
            lines.set(i, replacement);
            break;
        }

        if (!foundResourcePacks && enable) {
            enabledPacks.add(PACK_ID);
            lines.add("resourcePacks:" + formatPackList(enabledPacks));
            changed = true;
        }

        if (!changed) return;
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
