package git.artdeell.mojo.modding.modpacks.api;

import android.content.Context;
import android.widget.Toast;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.kdt.mcgui.ProgressLayout;

import git.artdeell.mojo.R;
import git.artdeell.mojo.MojoApplication;
import git.artdeell.mojo.instances.Instance;
import git.artdeell.mojo.instances.Instances;
import git.artdeell.mojo.progresskeeper.DownloaderProgressWrapper;
import git.artdeell.mojo.utils.DownloadUtils;
import git.artdeell.mojo.Tools;
import git.artdeell.mojo.downloader.Downloader;
import git.artdeell.mojo.downloader.TaskMetadata;
import git.artdeell.mojo.tasks.mojson.mirrors.DownloadMirror;
import git.artdeell.mojo.modding.fabric.FabriclikeUtils;
import git.artdeell.mojo.modding.forge.ForgelikeUtils;
import git.artdeell.mojo.modding.lwjgl3ify.Lwjgl3ifyUtils;
import git.artdeell.mojo.modding.modpacks.api.modloader.FabriclikeLoaderInstaller;
import git.artdeell.mojo.modding.modpacks.api.modloader.ForgelikeLoaderInstaller;
import git.artdeell.mojo.modding.modpacks.api.modloader.LoaderInstaller;
import git.artdeell.mojo.modding.modpacks.api.modloader.Lwjgl3ifyLoaderInstaller;
import git.artdeell.mojo.modding.modpacks.models.Constants;
import git.artdeell.mojo.modding.modpacks.models.ModDetail;
import git.artdeell.mojo.modding.modpacks.models.ModItem;
import git.artdeell.mojo.modding.modpacks.models.ModrinthIndex;
import git.artdeell.mojo.modding.modpacks.models.SearchFilters;
import git.artdeell.mojo.modding.modpacks.models.SearchResult;
import git.artdeell.mojo.utils.FileUtils;
import git.artdeell.mojo.utils.ZipUtils;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;import java.util.Collections;import java.util.Comparator;


import java.util.HashMap;
import java.util.Map;
import java.util.Arrays;
import java.util.zip.ZipFile;

public class ModrinthApi implements ModpackApi{
    private final ApiHandler mApiHandler;
    private final boolean mResourcePackMode;
    private final boolean mShaderPackMode;

    public ModrinthApi(){ this(false, false); }

    public ModrinthApi(boolean resourcePackMode){ this(resourcePackMode, false); }

    public ModrinthApi(boolean resourcePackMode, boolean shaderPackMode){
        mResourcePackMode = resourcePackMode;
        mShaderPackMode = shaderPackMode;
        mApiHandler = new ApiHandler("https://api.modrinth.com/v2");
    }

    /**
     * Modrinth version endpoints may not arrive in newest-first order.
     * Keep each release and its metadata together while sorting by publication date.
     */
    private static ArrayList<JsonObject> sortVersionsNewestFirst(JsonArray response) {
        ArrayList<JsonObject> versions = new ArrayList<>(response.size());
        for (int i = 0; i < response.size(); i++) {
            versions.add(response.get(i).getAsJsonObject());
        }
        Collections.sort(versions, new Comparator<JsonObject>() {
            @Override
            public int compare(JsonObject left, JsonObject right) {
                String leftDate = getPublishedDate(left);
                String rightDate = getPublishedDate(right);
                if (leftDate.isEmpty()) return rightDate.isEmpty() ? 0 : 1;
                if (rightDate.isEmpty()) return -1;
                // Modrinth publishes ISO-8601 UTC timestamps, which sort chronologically as strings.
                return rightDate.compareTo(leftDate);
            }
        });
        return versions;
    }

    private static String getPublishedDate(JsonObject version) {
        if (version == null || !version.has("date_published") || version.get("date_published").isJsonNull()) {
            return "";
        }
        return version.get("date_published").getAsString();
    }

    /**
     * Shader-pack releases are ordered by the newest Minecraft version they support,
     * not merely by their upload timestamp.
     */
    private static ArrayList<JsonObject> sortShaderVersionsByMinecraft(JsonArray response) {
        ArrayList<JsonObject> versions = new ArrayList<>();
        for (int i = 0; i < response.size(); i++) {
            versions.add(response.get(i).getAsJsonObject());
        }
        Collections.sort(versions, new Comparator<JsonObject>() {
            @Override
            public int compare(JsonObject left, JsonObject right) {
                String leftGameVersion = getLatestGameVersion(left);
                String rightGameVersion = getLatestGameVersion(right);
                int gameVersionOrder = compareMinecraftVersions(rightGameVersion, leftGameVersion);
                if (gameVersionOrder != 0) return gameVersionOrder;
                return getPublishedDate(right).compareTo(getPublishedDate(left));
            }
        });
        return versions;
    }

    private static String getLatestGameVersion(JsonObject version) {
        JsonArray gameVersions = version == null ? null : version.getAsJsonArray("game_versions");
        if (gameVersions == null || gameVersions.size() == 0) return "";
        String latest = "";
        for (int i = 0; i < gameVersions.size(); i++) {
            String candidate = gameVersions.get(i).getAsString();
            if (latest.isEmpty() || compareMinecraftVersions(candidate, latest) > 0) latest = candidate;
        }
        return latest;
    }

    private static int compareMinecraftVersions(String left, String right) {
        if (left == null || left.isEmpty()) return right == null || right.isEmpty() ? 0 : -1;
        if (right == null || right.isEmpty()) return 1;
        String[] leftParts = left.split("[^0-9]+");
        String[] rightParts = right.split("[^0-9]+");
        int count = Math.max(leftParts.length, rightParts.length);
        for (int i = 0; i < count; i++) {
            long leftPart = i < leftParts.length && !leftParts[i].isEmpty() ? parseVersionPart(leftParts[i]) : 0;
            long rightPart = i < rightParts.length && !rightParts[i].isEmpty() ? parseVersionPart(rightParts[i]) : 0;
            if (leftPart != rightPart) return Long.compare(leftPart, rightPart);
        }
        return left.compareToIgnoreCase(right);
    }

    private static long parseVersionPart(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static String titleCaseLoader(String loader) {
        if (loader == null || loader.isEmpty()) return "";
        String normalized = loader.toLowerCase(java.util.Locale.ROOT);
        if (normalized.equals("iris")) return "Iris";
        if (normalized.equals("optifine")) return "OptiFine";
        if (normalized.equals("fabric")) return "Fabric";
        if (normalized.equals("quilt")) return "Quilt";
        if (normalized.equals("forge")) return "Forge";
        if (normalized.equals("neoforge")) return "NeoForge";
        if (normalized.equals("canvas")) return "Canvas";
        return Character.toUpperCase(normalized.charAt(0)) + normalized.substring(1);
    }


    @Override
    public SearchResult searchMod(SearchFilters searchFilters, SearchResult previousPageResult) {
        ModrinthSearchResult modrinthSearchResult = (ModrinthSearchResult) previousPageResult;

        // Fixes an issue where the offset being equal or greater than total_hits is ignored
        if (modrinthSearchResult != null && modrinthSearchResult.previousOffset >= modrinthSearchResult.totalResultCount) {
            ModrinthSearchResult emptyResult = new ModrinthSearchResult();
            emptyResult.results = new ModItem[0];
            emptyResult.totalResultCount = modrinthSearchResult.totalResultCount;
            emptyResult.previousOffset = modrinthSearchResult.previousOffset;
            return emptyResult;
        }


        // Build the facets filters
        HashMap<String, Object> params = new HashMap<>();
        StringBuilder facetString = new StringBuilder();
        facetString.append("[");
        String projectType = mShaderPackMode ? "shader"
                : (mResourcePackMode ? "resourcepack" : (searchFilters.isModpack ? "modpack" : "mod"));
        facetString.append(String.format("[\"project_type:%s\"]", projectType));
        if(searchFilters.mcVersion != null && !searchFilters.mcVersion.isEmpty())
            facetString.append(String.format(",[\"versions:%s\"]", searchFilters.mcVersion));
        facetString.append("]");
        params.put("facets", facetString.toString());
        params.put("query", searchFilters.name);
        params.put("limit", 50);
        params.put("index", "relevance");
        if(modrinthSearchResult != null)
            params.put("offset", modrinthSearchResult.previousOffset);

        JsonObject response = mApiHandler.get("search", params, JsonObject.class);
        if(response == null) return null;
        JsonArray responseHits = response.getAsJsonArray("hits");
        if(responseHits == null) return null;

        ModItem[] items = new ModItem[responseHits.size()];
        for(int i=0; i<responseHits.size(); ++i){
            JsonObject hit = responseHits.get(i).getAsJsonObject();
            String author = hit.has("author") && !hit.get("author").isJsonNull()
                    ? hit.get("author").getAsString() : null;
            String description = hit.has("description") && !hit.get("description").isJsonNull()
                    ? hit.get("description").getAsString() : "";
            StringBuilder metadata = new StringBuilder();
            if (author != null && !author.isEmpty()) metadata.append("by ").append(author);
            if (hit.has("downloads") && !hit.get("downloads").isJsonNull()) {
                if (metadata.length() > 0) metadata.append(" · ");
                metadata.append(String.format(java.util.Locale.ROOT, "%,d downloads", hit.get("downloads").getAsLong()));
            }
            if (metadata.length() > 0) description = metadata + "\n" + description;

            items[i] = new ModItem(
                    Constants.SOURCE_MODRINTH,
                    !mResourcePackMode && !mShaderPackMode && hit.get("project_type").getAsString().equals("modpack"),
                    hit.get("project_id").getAsString(),
                    hit.get("title").getAsString(),
                    description,
                    hit.has("icon_url") && !hit.get("icon_url").isJsonNull()
                            ? hit.get("icon_url").getAsString() : null
            );
        }
        if(modrinthSearchResult == null) modrinthSearchResult = new ModrinthSearchResult();
        modrinthSearchResult.previousOffset += responseHits.size();
        modrinthSearchResult.results = items;
        modrinthSearchResult.totalResultCount = response.get("total_hits").getAsInt();
        return modrinthSearchResult;
    }

    @Override
    public ModDetail getModDetails(ModItem item) {
        if (mResourcePackMode || mShaderPackMode) return getPackDetails(item);
        if (item != null && item.isModpack) return getModpackDetails(item);

        JsonArray response = mApiHandler.get(String.format("project/%s/version", item.id), JsonArray.class);
        if(response == null) return null;
        ArrayList<String> names = new ArrayList<>();
        ArrayList<String> mcNames = new ArrayList<>();
        ArrayList<String> urls = new ArrayList<>();
        ArrayList<String> hashes = new ArrayList<>();
        ArrayList<String> gameVersionLists = new ArrayList<>();
        ArrayList<String> loaderLists = new ArrayList<>();
        ArrayList<String> fileNames = new ArrayList<>();

        ArrayList<JsonObject> orderedVersions = sortVersionsNewestFirst(response);
        for (int i = 0; i < orderedVersions.size(); i++) {
            JsonObject version = orderedVersions.get(i);
            JsonArray gameVersions = version.getAsJsonArray("game_versions");
            JsonArray loaders = version.getAsJsonArray("loaders");
            JsonArray files = version.getAsJsonArray("files");
            if (gameVersions == null || gameVersions.size() == 0 ||
                    loaders == null || loaders.size() == 0 ||
                    files == null || files.size() == 0) continue;

            JsonObject selectedFile = null;
            for (int fileIndex = 0; fileIndex < files.size(); fileIndex++) {
                JsonObject candidate = files.get(fileIndex).getAsJsonObject();
                String candidateName = candidate.has("filename") && !candidate.get("filename").isJsonNull()
                        ? candidate.get("filename").getAsString() : "";
                if (candidateName.toLowerCase(java.util.Locale.ROOT).endsWith(".jar")) {
                    if (selectedFile == null || (candidate.has("primary") && candidate.get("primary").getAsBoolean())) {
                        selectedFile = candidate;
                    }
                    if (candidate.has("primary") && candidate.get("primary").getAsBoolean()) break;
                }
            }
            if (selectedFile == null || !selectedFile.has("url") || selectedFile.get("url").isJsonNull()) continue;

            StringBuilder gameVersionText = new StringBuilder();
            for (int gameIndex = 0; gameIndex < gameVersions.size(); gameIndex++) {
                if (gameVersionText.length() > 0) gameVersionText.append(", ");
                gameVersionText.append(gameVersions.get(gameIndex).getAsString());
            }
            StringBuilder loaderText = new StringBuilder();
            for (int loaderIndex = 0; loaderIndex < loaders.size(); loaderIndex++) {
                String loader = loaders.get(loaderIndex).getAsString().toLowerCase(java.util.Locale.ROOT);
                if (loaderText.length() > 0) loaderText.append(", ");
                loaderText.append(loader);
            }

            names.add(version.has("name") ? version.get("name").getAsString() : "Mod version");
            mcNames.add(gameVersionText.toString());
            gameVersionLists.add(gameVersionText.toString());
            loaderLists.add(loaderText.toString());
            urls.add(selectedFile.get("url").getAsString());
            fileNames.add(selectedFile.get("filename").getAsString());
            JsonObject hashesMap = selectedFile.has("hashes") && selectedFile.get("hashes").isJsonObject()
                    ? selectedFile.getAsJsonObject("hashes") : null;
            hashes.add(hashesMap != null && hashesMap.has("sha1") && !hashesMap.get("sha1").isJsonNull()
                    ? hashesMap.get("sha1").getAsString() : null);
        }

        return new ModDetail(item,
                names.toArray(new String[0]),
                mcNames.toArray(new String[0]),
                urls.toArray(new String[0]),
                hashes.toArray(new String[0]),
                gameVersionLists.toArray(new String[0]),
                loaderLists.toArray(new String[0]),
                fileNames.toArray(new String[0]));
    }


    /**
     * Fetch Modrinth modpack releases. Modpacks are downloadable as .mrpack files,
     * so they must not pass through the regular mod parser that only accepts JARs.
     */
    private ModDetail getModpackDetails(ModItem item) {
        JsonArray response = mApiHandler.get(String.format("project/%s/version", item.id), JsonArray.class);
        if (response == null) return null;

        ArrayList<String> names = new ArrayList<>();
        ArrayList<String> urls = new ArrayList<>();
        ArrayList<String> hashes = new ArrayList<>();
        ArrayList<String> fileNames = new ArrayList<>();

        ArrayList<JsonObject> orderedVersions = sortVersionsNewestFirst(response);
        for (int i = 0; i < orderedVersions.size(); i++) {
            JsonObject version = orderedVersions.get(i);
            JsonArray files = version.getAsJsonArray("files");
            if (files == null || files.size() == 0) continue;

            JsonObject selectedFile = null;
            for (int fileIndex = 0; fileIndex < files.size(); fileIndex++) {
                JsonObject candidate = files.get(fileIndex).getAsJsonObject();
                String candidateName = candidate.has("filename") && !candidate.get("filename").isJsonNull()
                        ? candidate.get("filename").getAsString() : "";
                if (!candidateName.toLowerCase(java.util.Locale.ROOT).endsWith(".mrpack")) continue;

                boolean primary = candidate.has("primary") && !candidate.get("primary").isJsonNull()
                        && candidate.get("primary").getAsBoolean();
                if (selectedFile == null || primary) selectedFile = candidate;
                if (primary) break;
            }

            if (selectedFile == null || !selectedFile.has("url") || selectedFile.get("url").isJsonNull()) continue;
            String downloadUrl = selectedFile.get("url").getAsString();
            String fileName = selectedFile.has("filename") && !selectedFile.get("filename").isJsonNull()
                    ? selectedFile.get("filename").getAsString() : "";
            if (downloadUrl.isEmpty() || fileName.isEmpty()) continue;

            String versionName = version.has("name") && !version.get("name").isJsonNull()
                    ? version.get("name").getAsString() : "";
            String versionNumber = version.has("version_number") && !version.get("version_number").isJsonNull()
                    ? version.get("version_number").getAsString() : "";
            if (versionName.isEmpty()) versionName = versionNumber;
            if (versionName.isEmpty()) versionName = "Modpack version " + (i + 1);

            StringBuilder displayName = new StringBuilder(versionName);
            if (!versionNumber.isEmpty() && !versionNumber.equals(versionName)) {
                displayName.append(" (").append(versionNumber).append(")");
            }
            if (version.has("date_published") && !version.get("date_published").isJsonNull()) {
                String published = version.get("date_published").getAsString();
                if (published.length() >= 10) published = published.substring(0, 10);
                if (!published.isEmpty()) displayName.append(" · ").append(published);
            }
            if (version.has("version_type") && !version.get("version_type").isJsonNull()) {
                String type = version.get("version_type").getAsString();
                if (!type.isEmpty()) displayName.append(" · ").append(type);
            }

            JsonArray gameVersions = version.getAsJsonArray("game_versions");
            if (gameVersions != null && gameVersions.size() > 0) {
                displayName.append(" · MC ");
                int visibleVersions = Math.min(3, gameVersions.size());
                for (int gameIndex = 0; gameIndex < visibleVersions; gameIndex++) {
                    if (gameIndex > 0) displayName.append(", ");
                    displayName.append(gameVersions.get(gameIndex).getAsString());
                }
                if (gameVersions.size() > visibleVersions) {
                    displayName.append(" +").append(gameVersions.size() - visibleVersions);
                }
            }

            names.add(displayName.toString());
            urls.add(downloadUrl);
            fileNames.add(fileName);

            JsonObject hashesMap = selectedFile.has("hashes") && selectedFile.get("hashes").isJsonObject()
                    ? selectedFile.getAsJsonObject("hashes") : null;
            hashes.add(hashesMap != null && hashesMap.has("sha1") && !hashesMap.get("sha1").isJsonNull()
                    ? hashesMap.get("sha1").getAsString() : null);
        }

        return new ModDetail(item, names.toArray(new String[0]), new String[names.size()],
                urls.toArray(new String[0]), hashes.toArray(new String[0]),
                null, null, fileNames.toArray(new String[0]));
    }

    private ModDetail getPackDetails(ModItem item) {
        JsonArray response = mApiHandler.get(String.format("project/%s/version", item.id), JsonArray.class);
        if (response == null) return null;
        ArrayList<String> names = new ArrayList<>();
        ArrayList<String> urls = new ArrayList<>();
        ArrayList<String> hashes = new ArrayList<>();
        ArrayList<String> fileNames = new ArrayList<>();

        ArrayList<JsonObject> orderedVersions = mShaderPackMode
                ? sortShaderVersionsByMinecraft(response) : sortVersionsNewestFirst(response);
        for (int i = 0; i < orderedVersions.size(); i++) {
            JsonObject version = orderedVersions.get(i);
            JsonArray files = version.getAsJsonArray("files");
            if (files == null || files.size() == 0) continue;
            JsonObject selectedFile = null;
            for (int fileIndex = 0; fileIndex < files.size(); fileIndex++) {
                JsonObject candidate = files.get(fileIndex).getAsJsonObject();
                String candidateName = candidate.has("filename") && !candidate.get("filename").isJsonNull()
                        ? candidate.get("filename").getAsString() : "";
                if (candidateName.toLowerCase(java.util.Locale.ROOT).endsWith(".zip")) {
                    if (selectedFile == null || (candidate.has("primary") &&
                            !candidate.get("primary").isJsonNull() && candidate.get("primary").getAsBoolean())) selectedFile = candidate;
                    if (candidate.has("primary") && !candidate.get("primary").isJsonNull() &&
                            candidate.get("primary").getAsBoolean()) break;
                }
            }
            if (selectedFile == null || !selectedFile.has("url") || selectedFile.get("url").isJsonNull()) continue;
            String downloadUrl = selectedFile.get("url").getAsString();
            String fileName = selectedFile.has("filename") && !selectedFile.get("filename").isJsonNull()
                    ? selectedFile.get("filename").getAsString() : "";
            if (downloadUrl.isEmpty() || fileName.isEmpty()) continue;

            String versionName = version.has("name") && !version.get("name").isJsonNull()
                    ? version.get("name").getAsString() : "";
            String versionNumber = version.has("version_number") && !version.get("version_number").isJsonNull()
                    ? version.get("version_number").getAsString() : "";
            if (versionName.isEmpty()) versionName = versionNumber;
            if (versionName.isEmpty()) versionName = mShaderPackMode ? "Shader pack version" : "Resource pack version";
            StringBuilder displayName = new StringBuilder(versionName);
            if (!versionNumber.isEmpty() && !versionNumber.equals(versionName)) {
                displayName.append(" (").append(versionNumber).append(")");
            }

            if (mShaderPackMode) {
                ArrayList<String> gameVersionNames = new ArrayList<>();
                JsonArray gameVersions = version.getAsJsonArray("game_versions");
                if (gameVersions != null) {
                    for (int gameIndex = 0; gameIndex < gameVersions.size(); gameIndex++) {
                        gameVersionNames.add(gameVersions.get(gameIndex).getAsString());
                    }
                }
                Collections.sort(gameVersionNames, new Comparator<String>() {
                    @Override
                    public int compare(String left, String right) {
                        return compareMinecraftVersions(right, left);
                    }
                });
                if (!gameVersionNames.isEmpty()) {
                    displayName.append(" · ").append(android.text.TextUtils.join(", ", gameVersionNames));
                }

                JsonArray loaders = version.getAsJsonArray("loaders");
                ArrayList<String> loaderNames = new ArrayList<>();
                if (loaders != null) {
                    for (int loaderIndex = 0; loaderIndex < loaders.size(); loaderIndex++) {
                        String loaderName = titleCaseLoader(loaders.get(loaderIndex).getAsString());
                        if (!loaderName.isEmpty() && !loaderNames.contains(loaderName)) loaderNames.add(loaderName);
                    }
                }
                if (!loaderNames.isEmpty()) {
                    displayName.append(" · ").append(android.text.TextUtils.join(", ", loaderNames));
                }

                if (version.has("version_type") && !version.get("version_type").isJsonNull()) {
                    String type = version.get("version_type").getAsString();
                    if (!type.isEmpty()) displayName.append(" · ").append(type.toUpperCase(java.util.Locale.ROOT));
                }
            } else {
                if (version.has("date_published") && !version.get("date_published").isJsonNull()) {
                    String published = version.get("date_published").getAsString();
                    if (published.length() >= 10) published = published.substring(0, 10);
                    if (!published.isEmpty()) displayName.append(" · ").append(published);
                }
                if (version.has("version_type") && !version.get("version_type").isJsonNull()) {
                    String type = version.get("version_type").getAsString();
                    if (!type.isEmpty()) displayName.append(" · ").append(type);
                }
                JsonArray gameVersions = version.getAsJsonArray("game_versions");
                if (gameVersions != null && gameVersions.size() > 0) {
                    displayName.append(" · MC ");
                    int visibleVersions = Math.min(3, gameVersions.size());
                    for (int gameIndex = 0; gameIndex < visibleVersions; gameIndex++) {
                        if (gameIndex > 0) displayName.append(", ");
                        displayName.append(gameVersions.get(gameIndex).getAsString());
                    }
                    if (gameVersions.size() > visibleVersions) displayName.append(" +").append(gameVersions.size() - visibleVersions);
                }
            }

            names.add(displayName.toString());
            urls.add(downloadUrl);
            fileNames.add(fileName);
            JsonObject hashesMap = selectedFile.has("hashes") && selectedFile.get("hashes").isJsonObject()
                    ? selectedFile.getAsJsonObject("hashes") : null;
            hashes.add(hashesMap != null && hashesMap.has("sha1") && !hashesMap.get("sha1").isJsonNull()
                    ? hashesMap.get("sha1").getAsString() : null);
        }
        // Shader metadata is already composed above in the requested order, so avoid
        // ModDetail's generic MC/loader suffixes being appended a second time.
        return new ModDetail(item, names.toArray(new String[0]), new String[names.size()],
                urls.toArray(new String[0]), hashes.toArray(new String[0]), null, null, fileNames.toArray(new String[0]));
    }

    @Override
    public LoaderInstaller installModpack(ModDetail modDetail, int selectedVersion) throws IOException{
        if (modDetail == null || !modDetail.isModpack ||
                modDetail.versionNames == null || selectedVersion < 0 || selectedVersion >= modDetail.versionNames.length ||
                modDetail.versionUrls == null || selectedVersion >= modDetail.versionUrls.length ||
                modDetail.versionFileNames == null || selectedVersion >= modDetail.versionFileNames.length ||
                modDetail.versionUrls[selectedVersion] == null || modDetail.versionUrls[selectedVersion].isEmpty() ||
                modDetail.versionFileNames[selectedVersion] == null ||
                !modDetail.versionFileNames[selectedVersion].toLowerCase(java.util.Locale.ROOT).endsWith(".mrpack")) {
            throw new IOException("No valid Modrinth modpack version is selected. Please choose an available .mrpack version.");
        }
        return ModpackInstaller.downloadModpack(modDetail, selectedVersion, this::installMrpack);
    }

    public static String getSelectedMinecraftVersion() {
        ProfileCompatibility compatibility = getSelectedProfileCompatibility();
        return compatibility == null ? null : compatibility.minecraftVersion;
    }

    private static ProfileCompatibility getSelectedProfileCompatibility() {
        Instance instance = Instances.loadSelectedInstance();
        if (instance == null || instance.versionId == null) return null;
        String versionId = instance.versionId;
        String loader;
        String loaderPrefix;
        if (versionId.startsWith("fabric-loader-")) {
            loader = "fabric";
            loaderPrefix = "fabric-loader-";
        } else if (versionId.startsWith("quilt-loader-")) {
            loader = "quilt";
            loaderPrefix = "quilt-loader-";
        } else {
            return null;
        }
        String loaderAndGameVersion = versionId.substring(loaderPrefix.length());
        int separator = loaderAndGameVersion.lastIndexOf('-');
        if (separator <= 0 || separator == loaderAndGameVersion.length() - 1) return null;
        return new ProfileCompatibility(loader, loaderAndGameVersion.substring(separator + 1));
    }

    private static class ProfileCompatibility {
        final String loader;
        final String minecraftVersion;
        ProfileCompatibility(String loader, String minecraftVersion) {
            this.loader = loader;
            this.minecraftVersion = minecraftVersion;
        }
    }

    @Override
    public boolean isModVersionCompatible(ModDetail detail, int selectedVersion) {
        if (mResourcePackMode || mShaderPackMode) return true;
        if (detail == null || detail.versionGameVersions == null || detail.versionLoaders == null ||
                selectedVersion < 0 || selectedVersion >= detail.versionGameVersions.length ||
                selectedVersion >= detail.versionLoaders.length) return false;
        ProfileCompatibility compatibility = getSelectedProfileCompatibility();
        if (compatibility == null) return false;
        boolean hasGameVersion = Arrays.asList(detail.versionGameVersions[selectedVersion].split(",\\s*"))
                .contains(compatibility.minecraftVersion);
        boolean hasLoader = Arrays.asList(detail.versionLoaders[selectedVersion].split(",\\s*"))
                .contains(compatibility.loader);
        return hasGameVersion && hasLoader;
    }

    @Override
    public void handleModInstallation(Context context, ModDetail detail, int selectedVersion) {
        ProgressLayout.setProgress(ProgressLayout.INSTALL_MODPACK, 0, R.string.global_waiting);
        MojoApplication.sExecutorService.execute(() -> {
            try {
                if (mShaderPackMode) {
                    installShaderPack(detail, selectedVersion);
                    Tools.runOnUiThread(() -> Toast.makeText(context, R.string.shader_pack_download_success, Toast.LENGTH_SHORT).show());
                } else if (mResourcePackMode) {
                    installResourcePack(detail, selectedVersion);
                    Tools.runOnUiThread(() -> Toast.makeText(context, R.string.resource_pack_download_success, Toast.LENGTH_SHORT).show());
                } else {
                    installMod(detail, selectedVersion);
                    Tools.runOnUiThread(() -> Toast.makeText(context, R.string.mod_download_success, Toast.LENGTH_SHORT).show());
                }
            } catch (IOException e) {
                int errorMessage = mShaderPackMode ? R.string.shader_pack_download_failed
                        : (mResourcePackMode ? R.string.resource_pack_download_failed : R.string.mod_download_failed);
                Tools.showErrorRemote(context, errorMessage, e);
            } finally {
                ProgressLayout.clearProgress(ProgressLayout.INSTALL_MODPACK);
            }
        });
    }


    private void installResourcePack(ModDetail detail, int selectedVersion) throws IOException {
        if (detail == null || detail.versionFileNames == null || detail.versionUrls == null ||
                selectedVersion < 0 || selectedVersion >= detail.versionFileNames.length ||
                selectedVersion >= detail.versionUrls.length) throw new IOException("No downloadable resource-pack file is available for this version.");
        Instance instance = Instances.loadSelectedInstance();
        if (instance == null) throw new IOException("No Minecraft instance is selected.");
        String fileName = FileUtils.escapeFileName(detail.versionFileNames[selectedVersion]);
        if (!fileName.toLowerCase(java.util.Locale.ROOT).endsWith(".zip")) throw new IOException("The selected Modrinth file is not a ZIP resource pack.");

        File resourcePacksDirectory = new File(instance.getGameDirectory(), "resourcepacks");
        FileUtils.ensureDirectory(resourcePacksDirectory);
        File temporaryFile = File.createTempFile("axion-pack-", ".download", resourcePacksDirectory);
        try {
            String sha1 = detail.versionHashes != null && selectedVersion < detail.versionHashes.length
                    ? detail.versionHashes[selectedVersion] : null;
            if (sha1 == null) {
                DownloadUtils.downloadFileMonitored(detail.versionUrls[selectedVersion], temporaryFile, new byte[8192],
                        new DownloaderProgressWrapper(R.string.resource_pack_download_downloading, ProgressLayout.INSTALL_MODPACK));
            } else {
                DownloadUtils.ensureSha1(temporaryFile, sha1, () ->
                        DownloadUtils.downloadFileMonitored(detail.versionUrls[selectedVersion], temporaryFile, new byte[8192],
                                new DownloaderProgressWrapper(R.string.resource_pack_download_downloading, ProgressLayout.INSTALL_MODPACK)));
            }
            try (ZipFile archive = new ZipFile(temporaryFile)) {
                if (archive.getEntry("pack.mcmeta") == null) throw new IOException("The ZIP does not contain pack.mcmeta at its root and is not a valid resource-pack archive.");
            }
            File destination = new File(resourcePacksDirectory, fileName);
            if (destination.exists()) {
                String baseName = fileName.substring(0, fileName.length() - 4);
                int suffix = 1;
                do { destination = new File(resourcePacksDirectory, baseName + " (" + suffix++ + ").zip"); }
                while (destination.exists());
            }
            if (!temporaryFile.renameTo(destination)) throw new IOException("Unable to move the resource pack into the selected instance's resourcepacks folder.");
        } finally {
            if (temporaryFile.exists()) temporaryFile.delete();
        }
    }


    private void installShaderPack(ModDetail detail, int selectedVersion) throws IOException {
        if (detail == null || detail.versionFileNames == null || detail.versionUrls == null ||
                selectedVersion < 0 || selectedVersion >= detail.versionFileNames.length ||
                selectedVersion >= detail.versionUrls.length) {
            throw new IOException("No downloadable shader-pack ZIP is available for this version.");
        }
        Instance instance = Instances.loadSelectedInstance();
        if (instance == null) throw new IOException("No Minecraft instance is selected.");

        String fileName = FileUtils.escapeFileName(detail.versionFileNames[selectedVersion]);
        if (!fileName.toLowerCase(java.util.Locale.ROOT).endsWith(".zip")) {
            throw new IOException("The selected Modrinth shader-pack file is not a ZIP archive.");
        }

        File shaderPacksDirectory = new File(instance.getGameDirectory(), "shaderpacks");
        FileUtils.ensureDirectory(shaderPacksDirectory);
        File temporaryFile = File.createTempFile("axion-shader-", ".download", shaderPacksDirectory);
        try {
            String sha1 = detail.versionHashes != null && selectedVersion < detail.versionHashes.length
                    ? detail.versionHashes[selectedVersion] : null;
            if (sha1 == null) {
                DownloadUtils.downloadFileMonitored(detail.versionUrls[selectedVersion], temporaryFile, new byte[8192],
                        new DownloaderProgressWrapper(R.string.shader_pack_download_downloading, ProgressLayout.INSTALL_MODPACK));
            } else {
                DownloadUtils.ensureSha1(temporaryFile, sha1, () ->
                        DownloadUtils.downloadFileMonitored(detail.versionUrls[selectedVersion], temporaryFile, new byte[8192],
                                new DownloaderProgressWrapper(R.string.shader_pack_download_downloading, ProgressLayout.INSTALL_MODPACK)));
            }

            File destination = new File(shaderPacksDirectory, fileName);
            if (destination.exists()) {
                String baseName = fileName.substring(0, fileName.length() - 4);
                int suffix = 1;
                do {
                    destination = new File(shaderPacksDirectory, baseName + " (" + suffix++ + ").zip");
                } while (destination.exists());
            }
            if (!temporaryFile.renameTo(destination)) {
                throw new IOException("Unable to move the downloaded shader pack into the selected instance's shaderpacks folder.");
            }
        } finally {
            if (temporaryFile.exists()) temporaryFile.delete();
        }
    }

    private void installMod(ModDetail detail, int selectedVersion) throws IOException {
        if (!isModVersionCompatible(detail, selectedVersion)) {
            throw new IOException("This mod version does not match the selected Fabric/Quilt instance.");
        }
        if (detail.versionFileNames == null || selectedVersion < 0 ||
                selectedVersion >= detail.versionFileNames.length) {
            throw new IOException("Modrinth did not provide a downloadable JAR for this version.");
        }
        Instance instance = Instances.loadSelectedInstance();
        if (instance == null) throw new IOException("No Minecraft instance is selected.");

        String fileName = git.artdeell.mojo.utils.FileUtils.escapeFileName(detail.versionFileNames[selectedVersion]);
        if (!fileName.toLowerCase(java.util.Locale.ROOT).endsWith(".jar")) {
            throw new IOException("The selected Modrinth file is not a JAR.");
        }
        File modsDirectory = new File(instance.getGameDirectory(), "mods");
        git.artdeell.mojo.utils.FileUtils.ensureDirectory(modsDirectory);
        File destination = new File(modsDirectory, fileName);
        File temporaryFile = new File(modsDirectory, fileName + ".download");
        if (temporaryFile.exists() && !temporaryFile.delete()) {
            throw new IOException("Unable to prepare the mod download file.");
        }

        DownloadUtils.ensureSha1(temporaryFile, detail.versionHashes[selectedVersion], () ->
                DownloadUtils.downloadFileMonitored(
                        detail.versionUrls[selectedVersion],
                        temporaryFile,
                        new byte[8192],
                        new DownloaderProgressWrapper(R.string.mod_download_downloading, ProgressLayout.INSTALL_MODPACK)
                )
        );

        if (destination.exists() && !destination.delete()) {
            temporaryFile.delete();
            throw new IOException("Unable to replace the existing mod file.");
        }
        if (!temporaryFile.renameTo(destination)) {
            temporaryFile.delete();
            throw new IOException("Unable to move the downloaded mod into the mods folder.");
        }
    }

    public LoaderInstaller installLocalModpack(String modpackName, File modpackFile, String icon) throws IOException {
        return ModpackInstaller.installModpack(modpackName, modpackName, modpackFile, icon, this::installMrpack);
    }

    private static LoaderInstaller createInfo(ModrinthIndex modrinthIndex, File installDestination) throws IOException {
        if(modrinthIndex == null) return null;
        Map<String, String> dependencies = modrinthIndex.dependencies;
        String mcVersion = dependencies.get("minecraft");
        if(mcVersion == null) return null;
        String modLoaderVersion;
        if((modLoaderVersion = dependencies.get("forge")) != null) {
            return new ForgelikeLoaderInstaller(ForgelikeUtils.FORGE_UTILS, mcVersion, modLoaderVersion);
        } else if((modLoaderVersion = dependencies.get("fabric-loader")) != null) {
            return new FabriclikeLoaderInstaller(FabriclikeUtils.FABRIC_UTILS, mcVersion, modLoaderVersion);
        } else if((modLoaderVersion = dependencies.get("quilt-loader")) != null) {
            return new FabriclikeLoaderInstaller(FabriclikeUtils.QUILT_UTILS, mcVersion, modLoaderVersion);
        } else if((modLoaderVersion = dependencies.get("neoforge")) != null) {
            return new ForgelikeLoaderInstaller(ForgelikeUtils.NEOFORGE_UTILS, mcVersion, modLoaderVersion);
        } else if(dependencies.size() == 1) {
            // "Vanilla" pack. Possibly GT:NH, let's try to detect lwjgl3ify
            File lwjgl3ifyJar = Lwjgl3ifyUtils.detectLwjgl3ifyJar(installDestination);
            if(lwjgl3ifyJar != null) return new Lwjgl3ifyLoaderInstaller(lwjgl3ifyJar);
        }

        return null;
    }

    private LoaderInstaller installMrpack(File mrpackFile, File instanceDestination) throws IOException {
        try (ZipFile modpackZipFile = new ZipFile(mrpackFile)){
            ModrinthIndex modrinthIndex = Tools.GLOBAL_GSON.fromJson(
                    Tools.read(ZipUtils.getEntryStream(modpackZipFile, "modrinth.index.json")),
                    ModrinthIndex.class);
            try {
                new ModrinthDownloader().startDownloads(modrinthIndex.files, instanceDestination);
            }catch (InterruptedException e) {
                throw new IOException("NIY: InterruptedException", e);
            }
            ProgressLayout.setProgress(ProgressLayout.INSTALL_MODPACK, 0, R.string.modpack_download_applying_overrides, 1, 2);
            ZipUtils.zipExtract(modpackZipFile, "overrides/", instanceDestination);
            ProgressLayout.setProgress(ProgressLayout.INSTALL_MODPACK, 50, R.string.modpack_download_applying_overrides, 2, 2);
            ZipUtils.zipExtract(modpackZipFile, "client-overrides/", instanceDestination);
            return createInfo(modrinthIndex, instanceDestination);
        }
    }

    class ModrinthSearchResult extends SearchResult {
        int previousOffset;
    }

    static class ModrinthDownloader extends Downloader {
        public ModrinthDownloader() {
            super(ProgressLayout.INSTALL_MODPACK);
        }

        protected void startDownloads(ModrinthIndex.ModrinthIndexFile[] indexFiles, File instanceDestination) throws IOException, InterruptedException {
            String absoluteInstancePath = instanceDestination.getAbsolutePath();
            ArrayList<TaskMetadata> taskMetadatas = new ArrayList<>(indexFiles.length);
            for(ModrinthIndex.ModrinthIndexFile file : indexFiles) {
                File targetPath = new File(instanceDestination, file.path);
                if(!targetPath.getAbsolutePath().startsWith(absoluteInstancePath)) throw new IOException("Bad path!");
                FileUtils.ensureParentDirectory(targetPath);
                taskMetadatas.add(new TaskMetadata(
                        targetPath, new URL(file.downloads[0]), // TODO source selection
                        file.fileSize, file.hashes.sha1,
                        DownloadMirror.DOWNLOAD_CLASS_NONE
                ));
            }
            runDownloads(taskMetadatas);
        }
    }
}
