package git.artdeell.mojo.modding.modpacks.models;

import androidx.annotation.NonNull;

import java.util.Arrays;

public class ModDetail extends ModItem {
    public String[] versionNames;
    public String[] mcVersionNames;
    public String[] versionUrls;
    public String[] versionHashes;
    public String[] versionGameVersions;
    public String[] versionLoaders;
    public String[] versionFileNames;

    public ModDetail(ModItem item, String[] versionNames, String[] mcVersionNames,
                     String[] versionUrls, String[] hashes) {
        this(item, versionNames, mcVersionNames, versionUrls, hashes, null, null, null);
    }

    public ModDetail(ModItem item, String[] versionNames, String[] mcVersionNames,
                     String[] versionUrls, String[] hashes, String[] gameVersions,
                     String[] loaders, String[] fileNames) {
        super(item.apiSource, item.isModpack, item.id, item.title, item.description, item.imageUrl);
        this.versionNames = versionNames;
        this.mcVersionNames = mcVersionNames;
        this.versionUrls = versionUrls;
        this.versionHashes = hashes;
        this.versionGameVersions = gameVersions;
        this.versionLoaders = loaders;
        this.versionFileNames = fileNames;

        for (int i = 0; i < versionNames.length; i++) {
            String mcVersions = mcVersionNames != null && i < mcVersionNames.length ? mcVersionNames[i] : null;
            if (mcVersions != null && !mcVersions.isEmpty() && !versionNames[i].contains(mcVersions)) {
                versionNames[i] += " — MC " + mcVersions;
            }
            String loaderNames = loaders != null && i < loaders.length ? loaders[i] : null;
            if (loaderNames != null && !loaderNames.isEmpty()) {
                String displayLoaders = loaderNames.replace("fabric", "Fabric")
                        .replace("quilt", "Quilt")
                        .replace("forge", "Forge")
                        .replace("neoforge", "NeoForge");
                versionNames[i] += " — " + displayLoaders;
            }
        }
    }

    @NonNull
    @Override
    public String toString() {
        return "ModDetail{" +
                "versionNames=" + Arrays.toString(versionNames) +
                ", mcVersionNames=" + Arrays.toString(mcVersionNames) +
                ", versionIds=" + Arrays.toString(versionUrls) +
                ", id='" + id + ''' +
                ", title='" + title + ''' +
                ", description='" + description + ''' +
                ", imageUrl='" + imageUrl + ''' +
                ", apiSource=" + apiSource +
                ", isModpack=" + isModpack +
                '}';
    }
}
