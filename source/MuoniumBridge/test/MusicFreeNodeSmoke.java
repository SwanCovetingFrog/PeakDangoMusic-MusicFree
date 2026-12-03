import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.muoniumplayer.core.ncm.musicfree.MusicFreeNodeHost;

/** 用 Node 宿主加载 MusicFree 插件并搜索。 */
public final class MusicFreeNodeSmoke {
    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            System.err.println("usage: MusicFreeNodeSmoke <plugin.js> [query]");
            System.exit(2);
        }
        String path = args[0];
        // 避免 Windows 命令行编码问题：默认用 ASCII
        String query = args.length > 1 ? args[1] : "hello";
        System.out.println("Starting node host...");
        try (MusicFreeNodeHost host = MusicFreeNodeHost.start()) {
            System.out.println("Host ready. Loading " + path);
            JsonElement loaded = host.load(path);
            System.out.println("Loaded: " + loaded);
            System.out.println("Searching: " + query);
            long t0 = System.currentTimeMillis();
            JsonElement result = host.invokeMethod("search",
                    new com.google.gson.JsonPrimitive(query),
                    new com.google.gson.JsonPrimitive(1),
                    new com.google.gson.JsonPrimitive("music"));
            System.out.println("search in " + (System.currentTimeMillis() - t0) + "ms");
            System.out.println(String.valueOf(result).substring(0, Math.min(1000, String.valueOf(result).length())));
            if (result != null && result.isJsonObject()) {
                var data = result.getAsJsonObject().get("data");
                int n = data != null && data.isJsonArray() ? data.getAsJsonArray().size() : 0;
                System.out.println("tracks=" + n);
                if (n > 0) {
                    var first = data.getAsJsonArray().get(0);
                    JsonElement url = host.invokeMethod("getMediaSource", first, new com.google.gson.JsonPrimitive("standard"));
                    System.out.println("getMediaSource=" + url);
                    JsonElement lyr = host.invokeMethod("getLyric", first);
                    System.out.println("getLyric=" + String.valueOf(lyr).substring(0, Math.min(400, String.valueOf(lyr).length())));
                }
            }
        }
        System.out.println("NODE SMOKE DONE");
    }
}
