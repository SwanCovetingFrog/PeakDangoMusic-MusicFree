package com.muoniumplayer.core.ncm.musicfree;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.muoniumplayer.core.ncm.lxsource.LxHttp;
import com.muoniumplayer.core.ncm.lxsource.LxTranspiler;
import org.mozilla.javascript.BaseFunction;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.Function;
import org.mozilla.javascript.NativeArray;
import org.mozilla.javascript.Scriptable;
import org.mozilla.javascript.Undefined;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * MusicFree 插件宿主（Rhino + Closure ES5 转译）。
 * 插件协议：module.exports = { platform, search, getMediaSource, getLyric, ... }
 *
 * 注意：内部类继承了 ScriptableObject.get(String, Scriptable)，
 * 因此静态工具一律用 jsGet / jsStr 等前缀，避免与 Rhino 实例方法冲突。
 */
public final class MusicFreeRuntime {
    public static final long CALL_TIMEOUT_MS = 20_000L;

    private final ExecutorService loop = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "MusicFree-Rhino");
        t.setDaemon(true);
        return t;
    });

    private volatile Scriptable scope;
    private volatile Scriptable exports;
    private volatile String platform = "";
    private volatile String identity = "";
    private volatile boolean ready;

    private MusicFreeRuntime() {}

    public static MusicFreeRuntime start(Path scriptFile) throws Exception {
        String code = Files.readString(scriptFile, StandardCharsets.UTF_8);
        String id = scriptFile.toAbsolutePath() + ":" + Files.getLastModifiedTime(scriptFile).toMillis();
        MusicFreeRuntime rt = new MusicFreeRuntime();
        rt.identity = id;
        rt.load(code);
        return rt;
    }

    public String getPlatform() { return platform; }
    public String getIdentity() { return identity; }
    public boolean isReady() { return ready; }

    public boolean hasMethod(String name) {
        return jsGet(exports, name) instanceof Function;
    }

    /** 调用插件方法；args 为 Gson JSON；返回 Gson JSON。 */
    public JsonElement call(String method, JsonElement... args) throws Exception {
        CompletableFuture<JsonElement> future = new CompletableFuture<>();
        loop.execute(() -> {
            try {
                Context cx = enter();
                try {
                    Object fn = jsGet(exports, method);
                    if (!(fn instanceof Function)) {
                        future.complete(null);
                        return;
                    }
                    Object[] jsArgs = new Object[args.length];
                    for (int i = 0; i < args.length; i++) jsArgs[i] = gsonToJs(cx, scope, args[i]);
                    Object raw = ((Function) fn).call(cx, scope, scope, jsArgs);
                    future.complete(awaitJs(cx, raw, CALL_TIMEOUT_MS));
                } finally {
                    Context.exit();
                }
            } catch (Throwable t) {
                future.completeExceptionally(t instanceof Exception ? (Exception) t : new Exception(t));
            }
        });
        return future.get(CALL_TIMEOUT_MS + 5_000L, TimeUnit.MILLISECONDS);
    }

    public void shutdown() {
        ready = false;
        loop.shutdownNow();
    }

    // ---------------------------------------------------------------- load

    private void load(String rawCode) throws Exception {
        LxTranspiler.Outcome out = LxTranspiler.toEs5(rawCode);
        String code = out.code;
        if (code == null || code.isBlank()) throw new IllegalStateException("MusicFree 插件内容为空");
        if (out.messages != null && !out.messages.isEmpty() && !out.transpiled) {
            System.out.println("[MusicFree] transpile note: " + String.join("; ", out.messages));
        }

        CompletableFuture<Void> done = new CompletableFuture<>();
        loop.execute(() -> {
            try {
                Context cx = enter();
                try {
                    Scriptable s = cx.initStandardObjects();
                    scope = s;
                    Scriptable module = cx.newObject(s);
                    Scriptable exp = cx.newObject(s);
                    module.put("exports", module, exp);
                    s.put("module", s, module);
                    s.put("exports", s, exp);

                    installShims(cx, s);

                    String wrapped = "(function(require,module,exports,console,URL,process){\n" + code + "\n})";
                    Object fnObj = cx.evaluateString(s, wrapped, "musicfree-plugin", 1, null);
                    if (!(fnObj instanceof Function)) throw new IllegalStateException("插件包装失败");
                    Function fn = (Function) fnObj;
                    fn.call(cx, s, s, new Object[]{
                            s.get("require", s), module, exp,
                            s.get("console", s), s.get("URL", s), s.get("process", s)
                    });

                    Object def = jsGet(exp, "default");
                    Object inst = (def != null && def != Undefined.instance) ? def : exp;
                    if (!(inst instanceof Scriptable)) throw new IllegalStateException("插件 exports 无效");
                    exports = (Scriptable) inst;
                    platform = jsStr(jsGet(exports, "platform"), "");
                    if (platform.isBlank()) {
                        // 有的混淆插件把 platform 写在模块对象上但 defineProperty 延迟
                        platform = jsStr(jsGet(exp, "platform"), "");
                        if (platform.isBlank() && inst != exp) {
                            // 再试一层 default
                        }
                    }
                    if (platform.isBlank()) {
                        throw new IllegalStateException(
                                "插件缺少 platform 字段（不是 MusicFree 插件，或加载失败）。若这是 LX 脚本请改用 MusicFree 格式插件。");
                    }
                    ready = true;
                    done.complete(null);
                } finally {
                    Context.exit();
                }
            } catch (Throwable t) {
                done.completeExceptionally(t instanceof Exception ? (Exception) t : new Exception(t));
            }
        });
        try {
            done.get(35_000L, TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            Throwable root = e;
            while (root.getCause() != null && root.getCause() != root) root = root.getCause();
            String detail = root.getMessage() == null ? root.getClass().getSimpleName() : root.getMessage();
            throw new IllegalStateException("MusicFree 插件加载失败：" + detail, e);
        }
    }

    private static Context enter() {
        Context cx = Context.enter();
        cx.setLanguageVersion(Context.VERSION_ES6);
        cx.setOptimizationLevel(-1);
        return cx;
    }

    // ---------------------------------------------------------------- shims

    private void installShims(Context cx, Scriptable s) {
        // 覆盖 Promise：已 resolve 时同步回调，避免 Rhino 微任务队列不转导致 await 永远挂起 / 返回 {}
        installSyncPromise(cx, s);
        s.put("require", s, new BaseFunction() {
            @Override public String getFunctionName() { return "require"; }
            @Override public Object call(Context cx, Scriptable scope, Scriptable thisObj, Object[] args) {
                String name = args.length > 0 && args[0] != null ? Context.toString(args[0]) : "";
                return packageFor(cx, scope, name);
            }
        });
        s.put("console", s, consoleObj(cx, s));
        s.put("process", s, processObj(cx, s));
        s.put("URL", s, urlCtor(cx, s));
    }

    /**
     * 同步 Promise 垫片：resolve/reject 后 then 立刻执行。
     * Closure 把 async 转成依赖 Promise 的代码；Rhino 原生 Promise 需要微任务循环，
     * 这里不跑事件循环，所以必须用同步实现，否则 search 会返回空对象。
     */
    private void installSyncPromise(Context cx, Scriptable s) {
        String src =
                "(function(global){\n" +
                "function SP(executor){\n" +
                "  var self=this; self._s=0; self._v=undefined; self._c=[];\n" +
                "  function res(v){\n" +
                "    if(self._s)return;\n" +
                "    if(v&&typeof v.then==='function'){\n" +
                "      try{v.then(res,rej);}catch(e){rej(e);} return;\n" +
                "    }\n" +
                "    self._s=1; self._v=v;\n" +
                "    for(var i=0;i<self._c.length;i++)self._c[i]();\n" +
                "    self._c=[];\n" +
                "  }\n" +
                "  function rej(e){\n" +
                "    if(self._s)return;\n" +
                "    self._s=2; self._v=e;\n" +
                "    for(var i=0;i<self._c.length;i++)self._c[i]();\n" +
                "    self._c=[];\n" +
                "  }\n" +
                "  self.then=function(onOk,onErr){\n" +
                "    return new SP(function(resolve,reject){\n" +
                "      function handle(){\n" +
                "        try{\n" +
                "          if(self._s===1){\n" +
                "            var r=onOk?onOk(self._v):self._v;\n" +
                "            resolve(r);\n" +
                "          }else{\n" +
                "            if(onErr){ try{ resolve(onErr(self._v)); }catch(e){ reject(e); } }\n" +
                "            else reject(self._v);\n" +
                "          }\n" +
                "        }catch(e){ reject(e); }\n" +
                "      }\n" +
                "      if(self._s) handle(); else self._c.push(handle);\n" +
                "    });\n" +
                "  };\n" +
                "  self.catch=function(onErr){ return self.then(null,onErr); };\n" +
                "  self.finally=function(cb){ return self.then(function(v){cb();return v;},function(e){cb();throw e;}); };\n" +
                "  try{ executor(res,rej); }catch(e){ rej(e); }\n" +
                "}\n" +
                "SP.resolve=function(v){ return new SP(function(res){res(v);}); };\n" +
                "SP.reject=function(e){ return new SP(function(_,rej){rej(e);}); };\n" +
                "SP.all=function(arr){\n" +
                "  return new SP(function(resolve,reject){\n" +
                "    if(!arr||!arr.length){resolve([]);return;}\n" +
                "    var out=new Array(arr.length),n=0,done=false;\n" +
                "    function ok(i,v){ out[i]=v; if(++n===arr.length&&!done){done=true;resolve(out);} }\n" +
                "    for(var i=0;i<arr.length;i++){\n" +
                "      (function(i){\n" +
                "        SP.resolve(arr[i]).then(function(v){ok(i,v);},function(e){if(!done){done=true;reject(e);}});\n" +
                "      })(i);\n" +
                "    }\n" +
                "  });\n" +
                "};\n" +
                "SP.race=function(arr){\n" +
                "  return new SP(function(resolve,reject){\n" +
                "    for(var i=0;i<arr.length;i++) SP.resolve(arr[i]).then(resolve,reject);\n" +
                "  });\n" +
                "};\n" +
                "global.Promise=SP;\n" +
                "})(this);\n";
        cx.evaluateString(s, src, "promise-polyfill", 1, null);
    }

    private Scriptable packageFor(Context cx, Scriptable s, String name) {
        switch (name) {
            case "axios": return axios(cx, s);
            case "crypto-js": return cryptoJs(cx, s);
            case "he": return he(cx, s);
            case "qs": return qs(cx, s);
            case "dayjs": return dayjs(cx, s);
            default: {
                Scriptable o = cx.newObject(s);
                o.put("default", o, o);
                return o;
            }
        }
    }

    private Scriptable axios(Context cx, Scriptable s) {
        BaseFunction api = new BaseFunction() {
            @Override public String getFunctionName() { return "axios"; }
            @Override public Object call(Context cx, Scriptable scope, Scriptable thisObj, Object[] args) {
                if (args.length == 0 || !(args[0] instanceof Scriptable)) return resolved(cx, scope, null);
                Scriptable cfg = (Scriptable) args[0];
                String method = upperStr(jsStr(jsGet(cfg, "method"), "GET"));
                String url = jsStr(jsGet(cfg, "url"), "");
                Object data = jsGet(cfg, "data");
                Object params = jsGet(cfg, "params");
                Scriptable headers = asScriptable(jsGet(cfg, "headers"));
                if (params != null && params != Undefined.instance) {
                    String q = queryOf(params);
                    if (!q.isEmpty()) url = url + (url.contains("?") ? "&" : "?") + q;
                }
                String body = null;
                boolean jsonBody = false;
                if (data != null && data != Undefined.instance
                        && !method.equals("GET") && !method.equals("HEAD")) {
                    body = jsonOf(data);
                    jsonBody = body.trim().startsWith("{") || body.trim().startsWith("[");
                }
                Map<String, String> hdrs = headerMap(headers);
                if (jsonBody && hdrs.keySet().stream().noneMatch(k -> k.equalsIgnoreCase("Content-Type"))) {
                    hdrs.put("Content-Type", "application/json;charset=UTF-8");
                }
                JsonObject httpResult = perform(method, url, hdrs, body);
                Object jsResult = gsonToJs(cx, scope, httpResult);
                return resolved(cx, scope, jsResult);
            }
        };
        api.put("get", api, methodFn(cx, s, "GET"));
        api.put("post", api, methodFn(cx, s, "POST"));
        api.put("put", api, methodFn(cx, s, "PUT"));
        api.put("delete", api, methodFn(cx, s, "DELETE"));
        api.put("default", api, api);
        return api;
    }

    private BaseFunction methodFn(Context cx, Scriptable s, String method) {
        return new BaseFunction() {
            @Override public String getFunctionName() { return method.toLowerCase(Locale.ROOT); }
            @Override public Object call(Context cx, Scriptable scope, Scriptable thisObj, Object[] args) {
                String url = args.length > 0 ? Context.toString(args[0]) : "";
                Scriptable cfg = args.length > 1 && args[1] instanceof Scriptable ? (Scriptable) args[1] : null;
                Scriptable headers = cfg == null ? null : asScriptable(jsGet(cfg, "headers"));
                Object params = cfg == null ? null : jsGet(cfg, "params");
                Object data = cfg == null ? null : jsGet(cfg, "data");
                if (params != null && params != Undefined.instance) {
                    String q = queryOf(params);
                    if (!q.isEmpty()) url = url + (url.contains("?") ? "&" : "?") + q;
                }
                String body = null;
                boolean jsonBody = false;
                if (data != null && data != Undefined.instance
                        && !method.equals("GET") && !method.equals("HEAD")) {
                    body = jsonOf(data);
                    jsonBody = body.trim().startsWith("{") || body.trim().startsWith("[");
                }
                Map<String, String> hdrs = headerMap(headers);
                if (jsonBody && hdrs.keySet().stream().noneMatch(k -> k.equalsIgnoreCase("Content-Type"))) {
                    hdrs.put("Content-Type", "application/json;charset=UTF-8");
                }
                JsonObject httpResult = perform(method, url, hdrs, body);
                Object jsResult = gsonToJs(cx, scope, httpResult);
                return resolved(cx, scope, jsResult);
            }
        };
    }

    private JsonObject perform(String method, String url, Map<String, String> headers, String body) {
        // QQ 桌面搜索 musicu.fcg 常被风控返回空列表；改走公开 soso 接口并回填插件期望结构
        boolean qqSearch = body != null && url.contains("musicu.fcg") && body.contains("DoSearchForQQMusicDesktop");
        if (qqSearch) {
            return performQqSosoSearch(body, headers);
        }
        // QQ musicu.fcg：补 comm（其它模块仍可能用到）
        if (body != null && url.contains("musicu.fcg") && body.contains("req_1") && !body.contains("\"comm\"")) {
            body = "{\"comm\":{\"ct\":24,\"cv\":60000,\"ipv6\":false,\"os_ver\":\"\",\"session_id\":\"0\",\"device_id\":\"0\",\"guid\":\"0\",\"tmeAppID\":\"qqmusic\",\"authst\":\"\"},"
                    + body.substring(1);
        }
        byte[] bodyBytes = body == null ? null : body.getBytes(StandardCharsets.UTF_8);
        if (System.getProperty("peak.mf.debug") != null && body != null) {
            System.out.println("[MusicFree REQ] " + method + " " + url + " body=" + body.substring(0, Math.min(600, body.length()))
                    + " headers=" + headers);
        }
        java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        LxHttp.Response[] out = new LxHttp.Response[1];
        String[] err = new String[1];
        ExecutorService pool = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "MusicFree-Http");
            t.setDaemon(true);
            return t;
        });
        try {
            LxHttp.send(method, url, headers, bodyBytes, 15_000, pool, (error, resp) -> {
                if (error != null) err[0] = error;
                else out[0] = resp;
                latch.countDown();
            });
            if (!latch.await(20, TimeUnit.SECONDS)) throw new RuntimeException("HTTP timeout");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(e);
        } finally {
            pool.shutdownNow();
        }
        if (err[0] != null) throw new RuntimeException(err[0]);
        LxHttp.Response r = out[0];
        if (r == null) throw new RuntimeException("empty HTTP response");
        if (System.getProperty("peak.mf.debug") != null) {
            String preview = new String(r.body == null ? new byte[0] : r.body, StandardCharsets.UTF_8);
            System.out.println("[MusicFree HTTP] " + method + " " + url + " status=" + r.status
                    + " len=" + preview.length()
                    + " body=" + preview.substring(0, Math.min(800, preview.length())));
        }

        JsonObject res = new JsonObject();
        res.addProperty("status", r.status);
        res.addProperty("statusText", r.message == null ? "" : r.message);
        String text = new String(r.body == null ? new byte[0] : r.body, StandardCharsets.UTF_8);
        String t = text.trim();
        if (t.startsWith("{") || t.startsWith("[")) {
            try { res.add("data", JsonParser.parseString(t)); }
            catch (Exception e) { res.addProperty("data", text); }
        } else {
            res.addProperty("data", text);
        }
        JsonObject h = new JsonObject();
        try {
            JsonElement he = JsonParser.parseString(r.headersJson == null ? "{}" : r.headersJson);
            if (he.isJsonObject()) h = he.getAsJsonObject();
        } catch (Exception ignored) {}
        res.add("headers", h);
        return res;
    }

    /** 把 musicu 搜索请求改写成 soso，并转换成插件认识的 req_1 结构 */
    private JsonObject performQqSosoSearch(String musicuBody, Map<String, String> headers) {
        String query = "";
        int page = 1;
        int pageSize = 20;
        try {
            var root = JsonParser.parseString(musicuBody).getAsJsonObject();
            var param = root.getAsJsonObject("req_1").getAsJsonObject("param");
            query = param.has("query") ? param.get("query").getAsString() : "";
            if (param.has("page_num")) page = Math.max(1, param.get("page_num").getAsInt());
            if (param.has("num_per_page")) pageSize = Math.max(1, param.get("num_per_page").getAsInt());
        } catch (Exception ignored) { }
        String soso = "https://c.y.qq.com/soso/fcgi-bin/client_search_cp?format=json&p=" + page
                + "&n=" + pageSize + "&w=" + java.net.URLEncoder.encode(query, StandardCharsets.UTF_8)
                + "&cr=1&catZhida=1";
        Map<String, String> h = new java.util.LinkedHashMap<>();
        h.put("Referer", "https://y.qq.com/");
        h.put("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36");
        if (headers != null) h.putAll(headers);
        JsonObject inner = httpJson("GET", soso, h, null);
        // 包装成插件期望的 { req_1: { data: { meta, body } } }
        JsonObject meta = new JsonObject();
        JsonObject bodyWrap = new JsonObject();
        JsonObject songWrap = new JsonObject();
        JsonArray list = new JsonArray();
        int total = 0;
        try {
            var data = inner.has("data") && inner.get("data").isJsonObject() ? inner.getAsJsonObject("data") : inner;
            var song = data.has("song") && data.get("song").isJsonObject() ? data.getAsJsonObject("song") : null;
            if (song != null) {
                if (song.has("totalnum")) total = song.get("totalnum").getAsInt();
                if (song.has("list") && song.get("list").isJsonArray()) list = song.getAsJsonArray("list").deepCopy();
            }
        } catch (Exception ignored) { }
        meta.addProperty("sum", total);
        meta.addProperty("curpage", page);
        songWrap.add("list", list);
        bodyWrap.add("song", songWrap);
        JsonObject reqData = new JsonObject();
        reqData.add("meta", meta);
        reqData.add("body", bodyWrap);
        JsonObject req = new JsonObject();
        req.addProperty("code", 0);
        req.add("data", reqData);
        JsonObject out = new JsonObject();
        out.add("req_1", req);
        if (System.getProperty("peak.mf.debug") != null) {
            System.out.println("[MusicFree QQ-soso] q=" + query + " total=" + total + " list=" + list.size());
        }
        JsonObject res = new JsonObject();
        res.addProperty("status", 200);
        res.addProperty("statusText", "OK");
        res.add("data", out);
        res.add("headers", new JsonObject());
        return res;
    }

    private JsonObject httpJson(String method, String url, Map<String, String> headers, String body) {
        byte[] bodyBytes = body == null ? null : body.getBytes(StandardCharsets.UTF_8);
        java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        LxHttp.Response[] out = new LxHttp.Response[1];
        String[] err = new String[1];
        ExecutorService pool = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "MusicFree-Http2");
            t.setDaemon(true);
            return t;
        });
        try {
            LxHttp.send(method, url, headers, bodyBytes, 15_000, pool, (error, resp) -> {
                if (error != null) err[0] = error;
                else out[0] = resp;
                latch.countDown();
            });
            if (!latch.await(20, TimeUnit.SECONDS)) throw new RuntimeException("HTTP timeout");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(e);
        } finally {
            pool.shutdownNow();
        }
        if (err[0] != null) throw new RuntimeException(err[0]);
        LxHttp.Response r = out[0];
        if (r == null) throw new RuntimeException("empty HTTP response");
        String text = new String(r.body == null ? new byte[0] : r.body, StandardCharsets.UTF_8);
        try {
            var el = JsonParser.parseString(text);
            return el.isJsonObject() ? el.getAsJsonObject() : new JsonObject();
        } catch (Exception e) {
            JsonObject o = new JsonObject();
            o.addProperty("raw", text);
            return o;
        }
    }

    private Scriptable cryptoJs(Context cx, Scriptable s) {
        Scriptable o = cx.newObject(s);
        o.put("MD5", o, hashFn(cx, "MD5"));
        o.put("SHA1", o, hashFn(cx, "SHA-1"));
        o.put("SHA256", o, hashFn(cx, "SHA-256"));
        Scriptable enc = cx.newObject(s);
        enc.put("Hex", enc, token(cx, s, "Hex"));
        enc.put("Utf8", enc, token(cx, s, "Utf8"));
        enc.put("UTF8", enc, token(cx, s, "Utf8"));
        Scriptable b64 = cx.newObject(s);
        b64.put("name", b64, "Base64");
        b64.put("parse", b64, new BaseFunction() {
            @Override public String getFunctionName() { return "parse"; }
            @Override public Object call(Context cx, Scriptable scope, Scriptable thisObj, Object[] args) {
                String str = args.length > 0 ? Context.toString(args[0]) : "";
                byte[] bytes;
                try { bytes = Base64.getDecoder().decode(str.replaceAll("\\s", "")); }
                catch (Exception e) { bytes = new byte[0]; }
                return wordArray(cx, scope, bytes);
            }
        });
        enc.put("Base64", enc, b64);
        o.put("enc", o, enc);
        o.put("default", o, o);
        return o;
    }

    private BaseFunction hashFn(Context cx, String algo) {
        return new BaseFunction() {
            @Override public String getFunctionName() { return algo; }
            @Override public Object call(Context cx, Scriptable scope, Scriptable thisObj, Object[] args) {
                String msg = args.length > 0 ? Context.toString(args[0]) : "";
                try {
                    byte[] d = java.security.MessageDigest.getInstance(algo)
                            .digest(msg.getBytes(StandardCharsets.UTF_8));
                    return wordArray(cx, scope, d);
                } catch (Exception e) { throw new RuntimeException(e); }
            }
        };
    }

    private Scriptable token(Context cx, Scriptable s, String name) {
        Scriptable o = cx.newObject(s);
        o.put("name", o, name);
        return o;
    }

    private Scriptable wordArray(Context cx, Scriptable s, byte[] bytes) {
        Scriptable o = cx.newObject(s);
        o.put("sigBytes", o, bytes.length);
        o.put("toString", o, new BaseFunction() {
            @Override public String getFunctionName() { return "toString"; }
            @Override public Object call(Context cx, Scriptable scope, Scriptable thisObj, Object[] args) {
                String enc = "Hex";
                if (args.length > 0 && args[0] instanceof Scriptable) {
                    enc = jsStr(jsGet(args[0], "name"), "Hex");
                }
                if (enc.equalsIgnoreCase("Utf8") || enc.equalsIgnoreCase("UTF8"))
                    return new String(bytes, StandardCharsets.UTF_8);
                if (enc.equalsIgnoreCase("Base64"))
                    return Base64.getEncoder().encodeToString(bytes);
                StringBuilder sb = new StringBuilder(bytes.length * 2);
                for (byte b : bytes) sb.append(String.format("%02x", b));
                return sb.toString();
            }
        });
        return o;
    }

    private Scriptable he(Context cx, Scriptable s) {
        Scriptable o = cx.newObject(s);
        o.put("decode", o, new BaseFunction() {
            @Override public String getFunctionName() { return "decode"; }
            @Override public Object call(Context cx, Scriptable scope, Scriptable thisObj, Object[] args) {
                String t = args.length > 0 ? Context.toString(args[0]) : "";
                return t.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
                        .replace("&#39;", "'").replace("&nbsp;", " ").replace("&amp;", "&");
            }
        });
        o.put("default", o, o);
        return o;
    }

    private Scriptable qs(Context cx, Scriptable s) {
        Scriptable o = cx.newObject(s);
        o.put("stringify", o, new BaseFunction() {
            @Override public String getFunctionName() { return "stringify"; }
            @Override public Object call(Context cx, Scriptable scope, Scriptable thisObj, Object[] args) {
                return args.length > 0 ? queryOf(args[0]) : "";
            }
        });
        o.put("default", o, o);
        return o;
    }

    private Scriptable dayjs(Context cx, Scriptable s) {
        Scriptable o = cx.newObject(s);
        o.put("unix", o, new BaseFunction() {
            @Override public String getFunctionName() { return "unix"; }
            @Override public Object call(Context cx, Scriptable scope, Scriptable thisObj, Object[] args) {
                long n = args.length > 0 ? (long) Context.toNumber(args[0]) : 0L;
                if (n < 100_000_000_000L) n *= 1000L;
                return dayInst(cx, scope, n);
            }
        });
        o.put("default", o, o);
        return o;
    }

    private Scriptable dayInst(Context cx, Scriptable s, long ms) {
        Scriptable o = cx.newObject(s);
        o.put("valueOf", o, new BaseFunction() {
            @Override public String getFunctionName() { return "valueOf"; }
            @Override public Object call(Context cx, Scriptable scope, Scriptable thisObj, Object[] args) { return ms; }
        });
        o.put("format", o, new BaseFunction() {
            @Override public String getFunctionName() { return "format"; }
            @Override public Object call(Context cx, Scriptable scope, Scriptable thisObj, Object[] args) {
                String p = args.length > 0 ? Context.toString(args[0]) : "YYYY-MM-DD";
                java.util.Calendar c = java.util.Calendar.getInstance(Locale.ROOT);
                c.setTimeInMillis(ms);
                return p.replace("YYYY", String.valueOf(c.get(java.util.Calendar.YEAR)))
                        .replace("MM", String.format("%02d", c.get(java.util.Calendar.MONTH) + 1))
                        .replace("DD", String.format("%02d", c.get(java.util.Calendar.DAY_OF_MONTH)))
                        .replace("HH", String.format("%02d", c.get(java.util.Calendar.HOUR_OF_DAY)))
                        .replace("mm", String.format("%02d", c.get(java.util.Calendar.MINUTE)))
                        .replace("ss", String.format("%02d", c.get(java.util.Calendar.SECOND)));
            }
        });
        return o;
    }

    private Scriptable consoleObj(Context cx, Scriptable s) {
        Scriptable o = cx.newObject(s);
        for (String level : new String[]{"log", "info", "warn", "error", "debug"}) {
            o.put(level, o, new BaseFunction() {
                @Override public String getFunctionName() { return level; }
                @Override public Object call(Context cx, Scriptable scope, Scriptable thisObj, Object[] args) {
                    StringBuilder sb = new StringBuilder();
                    for (Object a : args) sb.append(a == null ? "null" : Context.toString(a)).append(' ');
                    System.out.println("[MusicFree:" + level + "] " + sb.toString().trim());
                    return Undefined.instance;
                }
            });
        }
        return o;
    }

    private Scriptable processObj(Context cx, Scriptable s) {
        Scriptable o = cx.newObject(s);
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        o.put("platform", o, os.contains("win") ? "windows" : os.contains("mac") ? "darwin" : "linux");
        o.put("version", o, "1.0.0-peak");
        o.put("env", o, cx.newObject(s));
        return o;
    }

    private Scriptable urlCtor(Context cx, Scriptable s) {
        return new BaseFunction() {
            @Override public String getFunctionName() { return "URL"; }
            @Override public Object call(Context cx, Scriptable scope, Scriptable thisObj, Object[] args) {
                String raw = args.length > 0 ? Context.toString(args[0]) : "";
                try {
                    java.net.URI uri = new java.net.URI(raw);
                    Scriptable o = cx.newObject(scope);
                    o.put("href", o, uri.toString());
                    o.put("protocol", o, uri.getScheme() == null ? "" : uri.getScheme());
                    o.put("host", o, uri.getHost() == null ? "" : uri.getHost());
                    o.put("pathname", o, uri.getPath() == null ? "" : uri.getPath());
                    o.put("toString", o, new BaseFunction() {
                        @Override public String getFunctionName() { return "toString"; }
                        @Override public Object call(Context cx, Scriptable scope, Scriptable thisObj, Object[] a) {
                            return uri.toString();
                        }
                    });
                    return o;
                } catch (Exception e) { return null; }
            }
        };
    }

    // ---------------------------------------------------------------- promise / convert

    private Object resolved(Context cx, Scriptable s, Object value) {
        // 统一走同步 Promise 垫片，保证 await 能拿到值
        try {
            Object sp = cx.evaluateString(s, "(function(v){return new Promise(function(res){res(v);});})", "wrap", 1, null);
            if (sp instanceof Function f) {
                return f.call(cx, s, s, new Object[]{value});
            }
        } catch (Exception ignored) { }
        Scriptable o = cx.newObject(s);
        final Object v = value;
        o.put("then", o, new BaseFunction() {
            @Override public String getFunctionName() { return "then"; }
            @Override public Object call(Context cx, Scriptable scope, Scriptable thisObj, Object[] args) {
                Object onOk = args.length > 0 ? args[0] : null;
                Object onErr = args.length > 1 ? args[1] : null;
                Object next;
                try {
                    if (onOk instanceof Function f) next = f.call(cx, scope, thisObj, new Object[]{v});
                    else next = v;
                } catch (Throwable err) {
                    if (onErr instanceof Function f) next = f.call(cx, scope, thisObj, new Object[]{err});
                    else throw err instanceof RuntimeException re ? re : new RuntimeException(err);
                }
                return resolved(cx, scope, next);
            }
        });
        o.put("catch", o, new BaseFunction() {
            @Override public String getFunctionName() { return "catch"; }
            @Override public Object call(Context cx, Scriptable scope, Scriptable thisObj, Object[] args) {
                return o;
            }
        });
        return o;
    }

    private JsonElement awaitJs(Context cx, Object raw, long timeoutMs) throws Exception {
        if (raw == null || raw == Undefined.instance) return null;
        if (!(raw instanceof Scriptable)) return jsToGson(raw);
        Scriptable sp = (Scriptable) raw;
        Object then = jsGet(sp, "then");
        if (!(then instanceof Function)) return jsToGson(raw);

        // 用同步 Promise 风格：then 立刻回调（垫片 Promise 已保证）
        CompletableFuture<Object> fut = new CompletableFuture<>();
        Function t = (Function) then;
        Object ok = new BaseFunction() {
            @Override public String getFunctionName() { return "__ok"; }
            @Override public Object call(Context cx, Scriptable scope, Scriptable thisObj, Object[] args) {
                fut.complete(args.length > 0 ? args[0] : null);
                return Undefined.instance;
            }
        };
        Object bad = new BaseFunction() {
            @Override public String getFunctionName() { return "__bad"; }
            @Override public Object call(Context cx, Scriptable scope, Scriptable thisObj, Object[] args) {
                fut.completeExceptionally(new RuntimeException(
                        args.length > 0 ? Context.toString(args[0]) : "rejected"));
                return Undefined.instance;
            }
        };
        t.call(cx, scope, sp, new Object[]{ok, bad});
        if (!fut.isDone()) {
            // 兜底：再等一小段（同步 Promise 应立刻完成）
            try {
                fut.get(Math.min(timeoutMs, 3000L), TimeUnit.MILLISECONDS);
            } catch (java.util.concurrent.TimeoutException te) {
                throw new IllegalStateException("插件 Promise 未完成（可能未使用同步 Promise 垫片）");
            }
        }
        Object result = fut.getNow(null);
        if (result instanceof Scriptable rs && jsGet(rs, "then") instanceof Function) {
            return awaitJs(cx, rs, timeoutMs);
        }
        return jsToGson(result);
    }

    private Object gsonToJs(Context cx, Scriptable s, JsonElement el) {
        if (el == null || el.isJsonNull()) return null;
        if (el.isJsonPrimitive()) {
            var p = el.getAsJsonPrimitive();
            if (p.isBoolean()) return p.getAsBoolean();
            if (p.isNumber()) {
                double d = p.getAsDouble();
                if (d == Math.floor(d) && !Double.isInfinite(d) && Math.abs(d) < Long.MAX_VALUE)
                    return (long) d;
                return d;
            }
            return p.getAsString();
        }
        if (el.isJsonArray()) {
            JsonArray a = el.getAsJsonArray();
            Scriptable arr = cx.newArray(s, a.size());
            for (int i = 0; i < a.size(); i++) arr.put(i, arr, gsonToJs(cx, s, a.get(i)));
            return arr;
        }
        Scriptable o = cx.newObject(s);
        for (var e : el.getAsJsonObject().entrySet()) {
            o.put(e.getKey(), o, gsonToJs(cx, s, e.getValue()));
        }
        return o;
    }

    private JsonElement jsToGson(Object v) {
        if (v == null || v == Undefined.instance) return JsonNull.INSTANCE;
        if (v instanceof JsonElement je) return je;
        if (v instanceof Boolean b) return new JsonPrimitive(b);
        if (v instanceof Number n) {
            double d = n.doubleValue();
            if (d == Math.floor(d) && !Double.isInfinite(d) && Math.abs(d) < 9e15)
                return new JsonPrimitive(n.longValue());
            return new JsonPrimitive(d);
        }
        if (v instanceof String s) return new JsonPrimitive(s);
        if (v instanceof Scriptable sp) {
            if (sp instanceof NativeArray arr) {
                JsonArray out = new JsonArray();
                int len = (int) arr.getLength();
                for (int i = 0; i < len; i++) out.add(jsToGson(arr.get(i, arr)));
                return out;
            }
            JsonObject o = new JsonObject();
            for (Object id : sp.getIds()) {
                Object val = propGet(sp, id);
                if (val == Undefined.instance || val == null) continue;
                o.add(String.valueOf(id), jsToGson(val));
            }
            return o;
        }
        return new JsonPrimitive(String.valueOf(v));
    }

    private String queryOf(Object params) {
        JsonElement el = jsToGson(params);
        if (!el.isJsonObject()) return "";
        StringBuilder sb = new StringBuilder();
        for (var e : el.getAsJsonObject().entrySet()) {
            if (sb.length() > 0) sb.append('&');
            String v = e.getValue().isJsonPrimitive() ? e.getValue().getAsString() : e.getValue().toString();
            try {
                sb.append(java.net.URLEncoder.encode(e.getKey(), "UTF-8"))
                        .append('=')
                        .append(java.net.URLEncoder.encode(v, "UTF-8"));
            } catch (Exception ex) {
                sb.append(e.getKey()).append('=').append(v);
            }
        }
        return sb.toString();
    }

    private Map<String, String> headerMap(Scriptable headers) {
        Map<String, String> map = new ConcurrentHashMap<>();
        if (headers == null) return map;
        for (Object id : headers.getIds()) {
            Object v = propGet(headers, id);
            if (v != null && v != Undefined.instance) {
                map.put(String.valueOf(id), Context.toString(v));
            }
        }
        return map;
    }

    // ---------------------------------------------------------------- helpers (避免与 ScriptableObject.get 冲突)

    private static Object jsGet(Object target, String name) {
        if (!(target instanceof Scriptable sp)) return null;
        Object v = sp.get(name, sp);
        return v == Undefined.instance ? null : v;
    }

    private static Object propGet(Scriptable sp, Object id) {
        if (id instanceof String s) return sp.get(s, sp);
        if (id instanceof Integer i) return sp.get(i.intValue(), sp);
        if (id instanceof Number n) return sp.get(n.intValue(), sp);
        return sp.get(String.valueOf(id), sp);
    }

    private static String jsStr(Object v, String def) {
        if (v == null || v == Undefined.instance) return def;
        return Context.toString(v);
    }

    private static String upperStr(String s) {
        return s == null ? "GET" : s.toUpperCase(Locale.ROOT);
    }

    private static Scriptable asScriptable(Object v) {
        return v instanceof Scriptable sp ? sp : null;
    }

    private static String jsonOf(Object data) {
        return new Gson().toJson(jsToGsonStatic(data));
    }

    private static JsonElement jsToGsonStatic(Object v) {
        if (v == null || v == Undefined.instance) return JsonNull.INSTANCE;
        if (v instanceof String s) return new JsonPrimitive(s);
        if (v instanceof Number n) {
            // 整数值必须出整型 JSON：QQ 等接口会把 20.0 / 0.0 当非法参数（code 2001）
            double d = n.doubleValue();
            if (d == Math.floor(d) && !Double.isInfinite(d) && Math.abs(d) <= Long.MAX_VALUE) {
                return new JsonPrimitive(n.longValue());
            }
            return new JsonPrimitive(d);
        }
        if (v instanceof Boolean b) return new JsonPrimitive(b);
        if (v instanceof Scriptable sp) {
            JsonObject o = new JsonObject();
            for (Object id : sp.getIds()) {
                Object val = propGet(sp, id);
                if (val == Undefined.instance || val == null) continue;
                o.add(String.valueOf(id), jsToGsonStatic(val));
            }
            return o;
        }
        return new JsonPrimitive(String.valueOf(v));
    }
}
