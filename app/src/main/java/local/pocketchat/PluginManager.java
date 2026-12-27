package local.pocketchat;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Shared singleton coordinator for PocketChat's modular desktop Bento workspace & .pcplugin ecosystem.
 * Shared identically by HomeWorkbenchScreen (AppHub.EXTENSIONS) and ExtensionsActivity.
 * Default state is strictly ZERO preinstalled plugins/widgets.
 */
final class PluginManager {
  interface Listener {
    void onPluginsChanged();
  }

  interface Callback<T> {
    void onSuccess(T value);
    void onError(String message);
  }

  @android.annotation.SuppressLint("StaticFieldLeak")
  private static PluginManager instance;

  static synchronized PluginManager get(Context context) {
    if (instance == null) {
      instance = new PluginManager(Profiles.global(context));
    }
    return instance;
  }

  private final Context app;
  private volatile PluginStore storage;
  private synchronized PluginStore store() {
    HotPathPolicy.requireWorker(Looper.getMainLooper().getThread());
    if (storage == null) storage = new PluginStore(new File(app.getFilesDir(), "plugins"));
    return storage;
  }
  private File catalogFile() { return new File(app.getFilesDir(), "plugins/catalog-cache.json"); }
  private final java.util.concurrent.atomic.AtomicBoolean loading = new java.util.concurrent.atomic.AtomicBoolean();
  private final java.util.ArrayList<Runnable> completions = new java.util.ArrayList<>();
  private boolean fetching;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
    Thread t = new Thread(r, "pocketchat-plugins");
    t.setDaemon(true);
    return t;
  });
  private final ExecutorService catalogIo = Executors.newSingleThreadExecutor(r -> {
    Thread t = new Thread(r, "pocketchat-plugins-catalog");
    t.setDaemon(true);
    return t;
  });
  private final Set<Listener> listeners = new CopyOnWriteArraySet<>();

  private volatile PluginStore.LocalSnapshot local = new PluginStore.LocalSnapshot(
      List.of(), new PluginStore.WorkspaceHeader("", ""));
  private volatile PluginManifest.Catalog cachedCatalog =
      new PluginManifest.Catalog(PluginManifest.SCHEMA_VERSION, "", List.of());
  private volatile boolean remoteCatalogRefreshed;

  private PluginManager(Context globalContext) {
    this.app = globalContext;
    reloadLocal();
  }

  void addListener(Listener listener) {
    if (listener != null) listeners.add(listener);
  }

  void removeListener(Listener listener) {
    if (listener != null) listeners.remove(listener);
  }

  private void workbenchChanged() {
    LinkSnapshots.boardChanged();
    CloudSyncManager.changed(app);
    LinkStream.emit("workbench", "workbench_updated", "");
  }

  private void notifyChanged() {
    local = store().snapshot(false);
    publish();
  }

  private void publish() {
    main.post(() -> {
      for (Listener l : listeners) {
        try {
          l.onPluginsChanged();
        } catch (RuntimeException ignored) {}
      }
    });
  }

  List<PluginStore.InstalledPlugin> installed() {
    return local.installed;
  }

  PluginStore.WorkspaceHeader workspaceHeader() {
    return local.header;
  }

  PluginStore.InstalledPlugin findInstalled(String id) {
    for (PluginStore.InstalledPlugin item : local.installed) {
      if (item.manifest.id.equals(id)) return item;
    }
    return null;
  }

  PluginManifest.Catalog catalog() { return cachedCatalog; }
  PluginStore.LocalSnapshot snapshot() { return local; }

  void reloadLocal() {
    if (!loading.compareAndSet(false,true)) return;
    io.execute(() -> {
      try {
        local = store().snapshot(true);
        if (!remoteCatalogRefreshed) {
          PluginManifest.Catalog offline = readOfflineCatalog();
          synchronized (completions) { if (!remoteCatalogRefreshed) cachedCatalog = offline; }
        }
        publish();
      } finally { loading.set(false); }
    });
  }

  void refreshCatalog(boolean force, int routeSlot, Runnable onComplete) {
    synchronized (completions) {
      if (!force && remoteCatalogRefreshed) {
        if (onComplete != null) main.post(onComplete);
        return;
      }
      if (onComplete != null) completions.add(onComplete);
      if (fetching) return;
      fetching = true;
    }
    catalogIo.execute(() -> {
      try {
        PluginRouteClient.BoundRoute route = PluginRouteClient.bind(app, routeSlot, true);
        PluginRouteClient.Response resp = PluginRouteClient.getWithTimeout(
            route,
            PluginManifest.DEFAULT_CATALOG_URL,
            Collections.singletonMap("Accept", "application/json"),
            PluginManifest.MAX_CATALOG_BYTES,
            3_500,
            4_500);
        if (resp.status >= 200 && resp.status < 300 && resp.body.length > 0) {
          String json = resp.text();
          PluginManifest.Catalog parsed = PluginManifest.parseCatalog(json);
          if (!parsed.plugins.isEmpty()) {
            PluginManifest.Catalog merged = PluginManifest.mergeCatalogs(readBundledMirrorCatalog(), parsed);
            synchronized (completions) {
              cachedCatalog = merged;
              remoteCatalogRefreshed = true;
            }
            try {
              File parent = catalogFile().getParentFile();
              if (parent != null && !parent.exists()) parent.mkdirs();
              J.write(catalogFile(), json);
            } catch (IOException ignored) {}
            publish();
          }
        }
      } catch (IOException ignored) {
        // Offline or restricted network: keep clean read-only mirror catalog without failing UI.
      } finally {
        synchronized (completions) {
          fetching = false;
          for (Runnable waiter : completions) main.post(waiter);
          completions.clear();
        }
      }
    });
  }

  void installFromCatalog(PluginManifest entry, int routeSlot, Callback<PluginStore.InstalledPlugin> callback) {
    io.execute(() -> {
      try {
        byte[] pkgBytes = null;
        String source = PluginStore.SOURCE_MARKETPLACE;
        try {
          PluginRouteClient.BoundRoute route = PluginRouteClient.bind(app, routeSlot, true);
          PluginRouteClient.Response resp = PluginRouteClient.getWithTimeout(
              route,
              entry.downloadUrl,
              Collections.singletonMap("Accept", "application/json"),
              PluginManifest.MAX_PACKAGE_BYTES + 1,
              3_500,
              4_500);
          if (resp.status >= 200 && resp.status < 300 && resp.body.length > 0 && resp.body.length <= PluginManifest.MAX_PACKAGE_BYTES) {
            if (entry.sha256.equals(Sha256.hash(resp.body))) {
              pkgBytes = resp.body;
            }
          }
        } catch (IOException ignored) {}

        if (pkgBytes == null) {
          pkgBytes = readMirrorAsset(entry.id + ".pcplugin");
          source = PluginStore.SOURCE_MIRROR;
        }
        if (pkgBytes == null || pkgBytes.length == 0) {
          throw new IOException("无法下载模块包，请检查网络连接后重试");
        }
        PluginStore.InstalledPlugin installed = store().install(pkgBytes, entry.sha256, source);
        notifyChanged();
        workbenchChanged();
        main.post(() -> callback.onSuccess(installed));
      } catch (IOException error) {
        String msg = error.getMessage() != null ? error.getMessage() : "模块安装失败";
        main.post(() -> callback.onError(msg));
      }
    });
  }

  void installFromUrl(String rawUrl, int routeSlot, Callback<PluginStore.InstalledPlugin> callback) {
    io.execute(() -> {
      try {
        String url = PluginManifest.requirePublicUrl(rawUrl, true, "模块链接");
        if (url.isEmpty()) throw new IOException("请输入有效的 HTTPS .pcplugin 链接");
        PluginRouteClient.BoundRoute route = PluginRouteClient.bind(app, routeSlot, true);
        PluginRouteClient.Response resp = PluginRouteClient.get(
            route,
            url,
            Collections.singletonMap("Accept", "application/json"),
            PluginManifest.MAX_PACKAGE_BYTES + 1);
        if (resp.status < 200 || resp.status >= 300) {
          throw new IOException("模块链接返回异常（HTTP " + resp.status + "）");
        }
        if (resp.body.length > PluginManifest.MAX_PACKAGE_BYTES) {
          throw new IOException("模块清单超出 256 KB 轻量化上限");
        }
        PluginStore.InstalledPlugin installed = store().install(resp.body, "", PluginStore.SOURCE_URL);
        notifyChanged();
        workbenchChanged();
        main.post(() -> callback.onSuccess(installed));
      } catch (IOException error) {
        String msg = error.getMessage() != null ? error.getMessage() : "链接导入失败";
        main.post(() -> callback.onError(msg));
      }
    });
  }

  void installFromJson(String rawJson, Callback<PluginStore.InstalledPlugin> callback) {
    io.execute(() -> {
      try {
        if (rawJson == null || rawJson.trim().isEmpty()) {
          throw new IOException("请粘贴 .pcplugin JSON 内容");
        }
        byte[] bytes = rawJson.trim().getBytes(StandardCharsets.UTF_8);
        PluginStore.InstalledPlugin installed = store().install(bytes, "", PluginStore.SOURCE_JSON);
        notifyChanged();
        workbenchChanged();
        main.post(() -> callback.onSuccess(installed));
      } catch (IOException error) {
        String msg = error.getMessage() != null ? error.getMessage() : "JSON 校验失败";
        main.post(() -> callback.onError(msg));
      }
    });
  }

  void createCustomTool(
      String name,
      String url,
      String iconSymbol,
      String accentHex,
      int defaultSlot,
      String description,
      String widgetSize,
      Callback<PluginStore.InstalledPlugin> callback) {
    io.execute(() -> {
      try {
        String id = PluginManifest.generateCustomId(name, System.currentTimeMillis());
        String json = PluginManifest.buildCustomWebToolJson(
            id, name, url, iconSymbol, accentHex, defaultSlot, description, widgetSize);
        PluginStore.InstalledPlugin installed = store().install(
            json.getBytes(StandardCharsets.UTF_8), "", PluginStore.SOURCE_TOOL);
        notifyChanged();
        workbenchChanged();
        main.post(() -> callback.onSuccess(installed));
      } catch (IOException error) {
        String msg = error.getMessage() != null ? error.getMessage() : "创建模块失败";
        main.post(() -> callback.onError(msg));
      }
    });
  }

  void createCustomNoteCard(
      String name,
      String noteBody,
      String iconSymbol,
      String accentHex,
      String widgetSize,
      Callback<PluginStore.InstalledPlugin> callback) {
    io.execute(() -> {
      try {
        String id = PluginManifest.generateCustomId(name, System.currentTimeMillis());
        String json = PluginManifest.buildCustomNoteCardJson(
            id, name, noteBody, iconSymbol, accentHex, widgetSize);
        PluginStore.InstalledPlugin installed = store().install(
            json.getBytes(StandardCharsets.UTF_8), "", PluginStore.SOURCE_NOTE);
        notifyChanged();
        workbenchChanged();
        main.post(() -> callback.onSuccess(installed));
      } catch (IOException error) {
        String msg = error.getMessage() != null ? error.getMessage() : "创建卡片失败";
        main.post(() -> callback.onError(msg));
      }
    });
  }

  void setWorkspaceHeader(String title, String subtitle, Runnable onDone) {
    io.execute(() -> {
      try {
        store().setWorkspaceHeader(title, subtitle);
        notifyChanged();
      } catch (IOException ignored) {}
      if (onDone != null) main.post(onDone);
    });
  }

  void updateAppearance(
      String id,
      String customTitle,
      String widgetSize,
      String customAccentHex,
      String customIconSymbol,
      Runnable onDone) {
    io.execute(() -> {
      try {
        store().updateAppearance(id, customTitle, widgetSize, customAccentHex, customIconSymbol);
        workbenchChanged();
        notifyChanged();
      } catch (IOException ignored) {}
      if (onDone != null) main.post(onDone);
    });
  }

  List<PluginStore.InstalledPlugin> installedForSync() throws IOException {
    return store().checkedInstalled();
  }

  // Called on the sync worker. The restore cursor may advance only after this write.
  void updateSyncedMemo(String data) throws IOException {
    if (!store().updateWidgetData(PluginManifest.ID_WIDGET_MEMO, data))
      throw new IOException("便签组件已变更");
    notifyChanged();
  }

  void editMemo(String id,java.util.function.Supplier<String> before,java.util.function.Supplier<String> after){
    io.execute(()->{
      try{
        SyncedWorkbenchStore.editMemo(app,store(),id,before.get(),after.get());
        workbenchChanged();
        notifyChanged();
      }catch(Exception failed){
        main.post(()->android.widget.Toast.makeText(app,"待办保存失败，请重试",android.widget.Toast.LENGTH_LONG).show());
        notifyChanged();
      }
    });
  }

  void saveNote(String id,String text,java.util.function.Consumer<Boolean> completed){
    io.execute(()->{
      boolean saved=false;
      try{
        String data=J.obj("text",text).toString();
        saved=store().updateWidgetData(id,data);
        if(saved){workbenchChanged();notifyChanged();}
      }catch(IOException|RuntimeException failed){ /* retain draft */ }
      boolean result=saved;
      main.post(()->completed.accept(result));
    });
  }

  void updateWidgetData(String id, String widgetDataJson, Runnable onDone) {
    updateWidget(id, () -> widgetDataJson, onDone);
  }

  void updateWidget(String id, java.util.function.Supplier<String> encode, Runnable onDone) {
    io.execute(() -> {
      try {
        store().updateWidgetData(id, encode.get());
        workbenchChanged();
        notifyChanged();
      } catch (IOException ignored) {}
      if (onDone != null) main.post(onDone);
    });
  }

  void setEnabled(String id, boolean enabled, Runnable onDone) {
    io.execute(() -> {
      try {
        store().setEnabled(id, enabled);
        notifyChanged();
      } catch (IOException ignored) {}
      if (onDone != null) main.post(onDone);
    });
  }

  void move(String id, int delta, Runnable onDone) {
    io.execute(() -> {
      try {
        store().move(id, delta);
        notifyChanged();
      } catch (IOException ignored) {}
      if (onDone != null) main.post(onDone);
    });
  }

  void uninstall(String id, Runnable onDone) {
    io.execute(() -> {
      try {
        store().uninstall(id);
        workbenchChanged();
        notifyChanged();
      } catch (IOException ignored) {}
      if (onDone != null) main.post(onDone);
    });
  }

  private PluginManifest.Catalog readBundledMirrorCatalog() {
    byte[] mirror = readMirrorAsset("catalog.json");
    if (mirror != null && mirror.length > 0) {
      try {
        return PluginManifest.parseCatalog(new String(mirror, StandardCharsets.UTF_8));
      } catch (IOException ignored) {}
    }
    return null;
  }

  private PluginManifest.Catalog readOfflineCatalog() {
    PluginManifest.Catalog mirrorCat = readBundledMirrorCatalog();
    if (catalogFile().isFile()) {
      try (InputStream in = new java.io.FileInputStream(catalogFile())) {
        PluginManifest.Catalog cached = PluginManifest.parseCatalog(J.text(in, PluginManifest.MAX_CATALOG_BYTES));
        return PluginManifest.mergeCatalogs(mirrorCat, cached);
      } catch (IOException ignored) {}
    }
    if (mirrorCat != null) return mirrorCat;
    return new PluginManifest.Catalog(PluginManifest.SCHEMA_VERSION, "", Collections.emptyList());
  }

  private byte[] readMirrorAsset(String filename) {
    try (InputStream in = app.getAssets().open("plugins-mirror/" + filename)) {
      return J.read(in, PluginManifest.MAX_CATALOG_BYTES);
    } catch (IOException unavailable) {
      return null;
    }
  }
}
