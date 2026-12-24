package local.pocketchat;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Capture the shown identities before opening a form. A later refresh cannot widen its scope. */
final class EnvironmentDialogsUi {
  private EnvironmentDialogsUi(){}

  static void showBatchGroup(WindowHomeActivity a) {
    if (a.selectedIds.isEmpty()) return;
    List<EnvironmentSpec.Identity> selection = new ArrayList<>(a.selectedEnvironments.values());
    ProfileCatalog catalog = ProfileCatalog.get(a);
    String common = catalog.item(selection.get(0).slot).optString("group");
    int hidden = 0;
    for (EnvironmentSpec.Identity identity : selection) {
      if (!common.equals(catalog.item(identity.slot).optString("group"))) common = "";
      if (!a.visibleIds.contains(identity.slot)) hidden++;
    }
    List<String> groups = new ArrayList<>();
    JSONArray rows = catalog.list();
    for (int i = 0; i < rows.length(); i++) {
      JSONObject row = rows.optJSONObject(i);
      String value = row.optString("group");
      if (row.optBoolean("created") && !value.isEmpty() && !groups.contains(value)) groups.add(value);
    }
    HomeManagementSheets.batch(a, common, groups, selection.size(), hidden,
        text -> a.finishSelectionUpdate(catalog.group(selection, text), selection.size()));
  }

  static void showCopyEnvironment(WindowHomeActivity a, JSONObject source) {
    if (a.preparing) return;
    ProfileCatalog catalog = ProfileCatalog.get(a);
    EnvironmentSpec.Identity expected = WindowHomeActivity.selectionIdentity(source);
    if (expected == null || !expected.equals(WindowHomeActivity.selectionIdentity(catalog.item(expected.slot)))) {
      a.showProblem("源环境已变化，请重试");
      return;
    }
    JSONObject target = WindowHomeActivity.firstEmptySlot(catalog.list());
    if (target == null) {
      a.showProblem("环境已满，请先删除不再使用的环境");
      return;
    }
    int destination = target.optInt("slot", -1), generation = target.optInt("generation", -1);
    HomeManagementSheets.copy(a, source.optString("name"), title -> {
      if (a.preparing) return;
      a.preparing = true;
      a.invalidateScreen();
      new Thread(() -> {
        String error = "";
        try {
          Profiles.copyConfiguration(Profiles.context(a, expected.slot), destination, generation, expected, title);
        } catch (Exception failure) {
          error = failure.getMessage() == null ? "复制未完成，请重试" : failure.getMessage();
        }
        String issue = error;
        a.handler.post(() -> {
          a.preparing = false;
          if (a.isFinishing() || a.isDestroyed()) return;
          a.invalidateScreen();
          a.refresh();
          if (!issue.isEmpty()) a.showProblem(issue);
        });
      }, "environment-copy").start();
    });
  }

  static void showMetadata(WindowHomeActivity a, JSONObject row) {
    EnvironmentSpec.Identity expected = WindowHomeActivity.selectionIdentity(row);
    if (expected == null) {
      a.showProblem("环境已变化，请刷新后重新选择");
      return;
    }
    HomeManagementSheets.metadata(a, row, (group, notes) -> {
      ProfileCatalog catalog = ProfileCatalog.get(a);
      try {
        boolean saved = catalog.withIdentity(expected, () -> catalog.details(expected.slot, group, notes));
        if (saved) a.refresh();
        return saved;
      } catch (Exception unavailable) {
        return false;
      }
    });
  }
}
