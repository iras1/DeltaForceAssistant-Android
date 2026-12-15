package local.delta.collector;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.text.InputFilter;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListPopupWindow;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Scanner;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class StrategyPanel {
    private static final String PRESETS = Production.SAVED;
    private static final String ACTIVE = Production.ACTIVE;
    private static final String BEST = "联机最高时薪";
    private static final String RANKED = Production.TOP;
    private static final String NO_CRAFT = Production.NONE;
    private static final String CURRENT = "当前配方";
    private static final String LEGACY_QUEUE = "自定义队列";
    private static final String[] DEPARTMENTS = {"tech", "work", "medical", "armor"};

    private final Main app;
    private final Console desk;
    private final SharedPreferences prefs;
    private final List<List<String>> bundled = new ArrayList<>();
    private Runnable refreshRecipePicker;
    private QueuePanel queuePanel;

    StrategyPanel(Main app, Console desk) {
        this.app = app;
        this.desk = desk;
        this.prefs = app.getPreferences(0);
    }

    void show(LinearLayout parent) {
        migrate();
        parent.removeAllViews();
        String selected = active();
        boolean online = BEST.equals(selected);
        JSONObject plan = plans().optJSONObject(selected);
        boolean queued = Production.enabled(plan);
        if (refreshRecipePicker != null) refreshRecipePicker.run();
        if (queuePanel != null) queuePanel.refresh();

        LinearLayout controls = new LinearLayout(app);
        parent.addView(controls);
        Button selector = desk.action(controls, selected, () -> {});
        selector.setOnClickListener(v -> selectPlan(parent, v));
        selector.setSingleLine(true);
        selector.setEllipsize(TextUtils.TruncateAt.END);
        Button add = desk.action(controls, "", () -> managePlans(parent));
        desk.press(add, desk.accent, 12);
        add.setCompoundDrawables(desk.icon("plus", 20, desk.onAccent), null, null, null);
        add.setPadding(desk.d(14), 0, 0, 0);
        selector.setGravity(Gravity.CENTER_VERTICAL);
        selector.setPadding(desk.d(15), 0, desk.d(13), 0);
        selector.setCompoundDrawables(null, null, desk.icon("down", 16, desk.muted), null);
        desk.press(selector, desk.surface, 12);
        LinearLayout.LayoutParams addSize = (LinearLayout.LayoutParams) add.getLayoutParams();
        addSize.width = desk.d(48);
        addSize.weight = 0;
        add.setLayoutParams(addSize);
        add.setContentDescription("配置制造规划");
        desk.gap(parent, 4);

        for (int row = 0; row < 2; row++) {
            LinearLayout pair = new LinearLayout(app);
            parent.addView(pair);
            for (int column = 0; column < 2; column++) {
                int dept = row * 2 + column;
                LinearLayout card = desk.column();
                desk.press(card, desk.surface, 16);
                card.setPadding(desk.d(12), desk.d(10), desk.d(12), desk.d(10));
                LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, -1, 1);
                size.setMargins(desk.d(column * 4), 0, desk.d((1 - column) * 4), desk.d(8));
                pair.addView(card, size);
                TextView station=desk.stationName(card, dept);
                if(!online)station.setCompoundDrawables(station.getCompoundDrawables()[0], null,
                        desk.icon("down", 14, desk.muted), null);
                TextView value = desk.label(card, recipeLabel(dept),
                        14, online ? desk.muted : desk.accent);
                value.setMaxLines(2);
                value.setEllipsize(TextUtils.TruncateAt.END);
                card.setMinimumHeight(desk.d(74));
                card.setEnabled(!online);
                if (queued) {
                    Production.Entry head=Production.Queue.read(plan,dept).current();
                    String amount=head==null?"0":head.count();
                    desk.gap(card,3);
                    desk.label(card,"剩余 "+amount+" 次",12,desk.muted);
                    card.setOnClickListener(v -> openQueue(dept));
                } else if (!online) card.setOnClickListener(v -> selectRecipe(parent, dept));
            }
        }

        LinearLayout extras = new LinearLayout(app);
        parent.addView(extras);
        String budget = prefs.getBoolean("budgetLimited", true) ? "补料预算" : "补料预算不限";
        desk.action(extras, budget, () -> {
            if (canEdit()) new BudgetPanel(desk).open(() -> show(parent));
        });
        Button queue = desk.action(extras, "队列模式", () -> toggleQueue(parent));
        queue.setSelected(queued);
        if(queued) {
            desk.press(queue,desk.accent,12);
            queue.setTextColor(desk.onAccent);
            desk.leading(queue,"check",17,desk.onAccent);
            queue.setGravity(Gravity.CENTER);
            queue.setPadding(desk.d(14),0,desk.d(14),0);
        }
        queue.setEnabled(!online);
        if (online) queue.setAlpha(0.45f);
        if (!desk.marketError.isEmpty()) {
            LinearLayout recovery = new LinearLayout(app);
            parent.addView(recovery);
            desk.action(recovery, "重新获取行情", desk::loadMarket);
        }
    }

    String recipeLabel(int dept) {
        String recipe = prefs.getString("recipe" + dept, "");
        if (BEST.equals(active())) return rankedRecipe(dept);
        if (RANKED.equals(recipe)) return rankedLabel(dept);
        if(!StationLevel.allowed(prefs,dept,desk.stationLevel(dept),recipe))
            return recipe+"（未解锁）";
        return recipe.isEmpty() ? NO_CRAFT : recipe;
    }

    String rankedLabel(int dept) {
        return RANKED + "（" + rankedRecipe(dept) + "）";
    }

    private String rankedRecipe(int dept) {
        if (desk.stationLocked(dept)) return "未解锁";
        String recipe = desk.bestRecipe(dept);
        return recipe.isEmpty() ? onlinePlaceholder() : recipe;
    }

    private String onlinePlaceholder() {
        if (desk.loading) return "正在获取行情";
        return desk.marketError.isEmpty() ? "暂无收益配方" : "行情暂不可用";
    }

    boolean canEdit() {
        if (!app.busy && (!app.taskActive() || app.nextPass>0)) return true;
        Toast.makeText(app, "请等待当前操作完成", Toast.LENGTH_SHORT).show();
        return false;
    }

    private String active() {
        return prefs.getString(ACTIVE, "");
    }

    private JSONObject plans() {
        try {
            return new JSONObject(prefs.getString(PRESETS, "{}"));
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    private JSONObject profile(JSONArray recipes, JSONArray queues) {
        JSONObject result = new JSONObject();
        put(result, "recipes", recipes);
        put(result, "queues", queues);
        return result;
    }

    private static void put(JSONObject object, String key, Object value) {
        try {
            object.put(key, value);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void put(JSONArray array, int index, String value) {
        try {
            array.put(index, value);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private JSONArray prefValues(String key) {
        JSONArray values = new JSONArray();
        for (int dept = 0; dept < DEPARTMENTS.length; dept++) {
            values.put(prefs.getString(key + dept, ""));
        }
        return values;
    }

    private void migrate() {
        JSONObject saved = plans();
        boolean changed = false;
        JSONArray oldQueues = prefValues("queue");
        Iterator<String> names = saved.keys();
        while (names.hasNext()) {
            String name = names.next();
            JSONArray oldRecipes = saved.optJSONArray(name);
            if (oldRecipes != null) {
                put(saved, name, profile(oldRecipes, oldQueues));
                changed = true;
            }
        }
        String selected = active();
        if (!BEST.equals(selected) && saved.optJSONObject(selected) == null) {
            selected = nextName(saved, CURRENT);
            put(saved, selected, profile(prefValues("recipe"), oldQueues));
            changed = true;
        }
        if (changed) prefs.edit().putString(PRESETS, saved.toString()).putString(ACTIVE, selected).apply();
    }

    private ArrayList<String> planNames(JSONObject saved) {
        ArrayList<String> names = new ArrayList<>();
        names.add(BEST);
        Iterator<String> keys = saved.keys();
        while (keys.hasNext()) {
            String name = keys.next();
            if (!BEST.equals(name) && saved.optJSONObject(name) != null) names.add(name);
        }
        return names;
    }

    private void writeActive(SharedPreferences.Editor edit, JSONObject saved, String name) {
        JSONObject plan = saved.optJSONObject(name);
        boolean online = BEST.equals(name);
        JSONArray recipes = online ? new JSONArray() : plan.optJSONArray("recipes");
        JSONArray queues = online ? new JSONArray() : plan.optJSONArray("queues");
        for (int dept = 0; dept < DEPARTMENTS.length; dept++) {
            String recipe = online ? RANKED : recipes.optString(dept, "");
            if (Production.enabled(plan)) recipe=Production.Queue.read(plan,dept).recipe();
            edit.putString("recipe"+dept,recipe);
            edit.putString("queue" + dept, queues.optString(dept, ""));
        }
        edit.putString(ACTIVE, name);
    }

    private void selectPlan(LinearLayout parent, View anchor) {
        if (!canEdit()) return;
        JSONObject saved = plans();
        ArrayList<String> names = planNames(saved);
        ArrayList<String> labels = new ArrayList<>();
        for (String name : names) labels.add((name.equals(active()) ? "✓  " : "    ") + name);
        ListPopupWindow popup = new ListPopupWindow(app);
        popup.setAnchorView(anchor);
        popup.setWidth(anchor.getWidth());
        popup.setVerticalOffset(desk.d(4));
        popup.setModal(true);
        popup.setAdapter(new ArrayAdapter<>(app, android.R.layout.simple_list_item_1, labels));
        popup.setOnItemClickListener((list, view, index, id) -> {
            if (!canEdit()) return;
            popup.dismiss();
            SharedPreferences.Editor edit = prefs.edit();
            writeActive(edit, plans(), names.get(index));
            edit.apply();
            show(parent);
        });
        popup.show();
    }

    private void managePlans(LinearLayout parent) {
        if (!canEdit()) return;
        Dialog sheet = new Dialog(app);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout content = desk.column();
        content.setPadding(desk.d(16), desk.d(14), desk.d(16), desk.d(16));
        content.setBackground(desk.shape(desk.surface, 16));
        sheet.setContentView(content);
        desk.label(content, "规划配置", 20, desk.ink).setTypeface(null, Typeface.BOLD);
        desk.gap(content, 8);
        ScrollView scroll = new ScrollView(app);
        LinearLayout rows = desk.column();
        scroll.addView(rows);
        content.addView(scroll);
        LinearLayout footer = new LinearLayout(app);
        content.addView(footer);
        Button create = desk.action(footer, "新建空规划", () -> createPlan(parent, sheet));
        desk.press(create, desk.accent, 12);
        create.setTextColor(desk.onAccent);

        renderPlans(parent, sheet, rows);
        Window window = sheet.getWindow();
        if (window == null) return;
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setGravity(Gravity.BOTTOM);
        sheet.show();
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private void renderPlans(LinearLayout parent, Dialog sheet, LinearLayout rows) {
        JSONObject saved = plans();
        ArrayList<String> names = planNames(saved);
        rows.removeAllViews();
        ScrollView scroll = (ScrollView) rows.getParent();
        ViewGroup.LayoutParams size = scroll.getLayoutParams();
        int maxHeight = app.getResources().getDisplayMetrics().heightPixels / 2;
        size.height = Math.min(maxHeight, desk.d(56) * names.size());
        scroll.setLayoutParams(size);

        for (String name : names) {
            boolean selected = name.equals(active());
            LinearLayout row = new LinearLayout(app);
            row.setGravity(Gravity.CENTER_VERTICAL);
            rows.addView(row, -1, desk.d(56));
            row.setBackground(desk.shape(selected ? desk.tint : desk.surface, 12));
            TextView label = desk.label(null, (selected ? "✓  " : "    ") + name,
                    15, selected ? desk.accent : desk.ink);
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setGravity(Gravity.CENTER_VERTICAL);
            label.setPadding(desk.d(10), 0, 0, 0);
            label.setOnClickListener(v -> {
                if (!canEdit()) return;
                SharedPreferences.Editor edit = prefs.edit();
                writeActive(edit, plans(), name);
                edit.apply();
                sheet.dismiss();
                show(parent);
            });
            row.addView(label, new LinearLayout.LayoutParams(0, -1, 1));
            if (!BEST.equals(name)) {
                icon(row, "copy", "复制 " + name, () -> editName(parent, sheet, rows, name, true));
                icon(row, "edit", "改名 " + name, () -> editName(parent, sheet, rows, name, false));
                icon(row, "trash", "删除 " + name, () -> deletePlan(parent, sheet, rows, name));
            }
        }
    }

    private void icon(LinearLayout row, String glyph, String description, Runnable action) {
        Button button = desk.action(row, "", action);
        desk.press(button, Color.TRANSPARENT, 10);
        button.setPadding(desk.d(13), 0, 0, 0);
        button.setCompoundDrawables(desk.icon(glyph, 18, glyph.equals("trash") ? desk.danger : desk.muted), null, null, null);
        button.setContentDescription(description);
        LinearLayout.LayoutParams size = (LinearLayout.LayoutParams) button.getLayoutParams();
        size.width = desk.d(44);
        size.weight = 0;
        button.setLayoutParams(size);
    }

    private String nextName(JSONObject saved, String base) {
        if (!saved.has(base)) return base;
        for (int i = 2; ; i++) {
            String name = base + " " + i;
            if (!saved.has(name)) return name;
        }
    }

    private void createPlan(LinearLayout parent, Dialog sheet) {
        if (!canEdit() || !loadCatalog()) return;
        JSONObject saved = plans();
        int index = 1;
        while (saved.has("策略" + index)) index++;
        String name = "策略" + index;
        JSONArray recipes = new JSONArray();
        JSONArray queues = new JSONArray();
        for (int dept=0; dept<DEPARTMENTS.length; dept++) {
            String[] available=catalog(dept);
            recipes.put(available.length==0?NO_CRAFT:available[0]);
            queues.put("");
        }
        put(saved, name, profile(recipes, queues));
        SharedPreferences.Editor edit = prefs.edit().putString(PRESETS, saved.toString());
        writeActive(edit, saved, name);
        edit.apply();
        show(parent);
        sheet.dismiss();
    }

    private void editName(LinearLayout parent, Dialog sheet, LinearLayout rows, String original, boolean copy) {
        if (!canEdit()) return;
        LinearLayout box = dialogColumn();
        EditText field = dialogField();
        field.setHint("规划名称");
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(32)});
        field.setText(copy ? nextName(plans(), original + " 副本") : original);
        field.selectAll();
        box.addView(field);
        AlertDialog dialog = new AlertDialog.Builder(app).setTitle(copy ? "复制规划" : "改名规划")
                .setView(box).setNegativeButton("取消", null).setPositiveButton("保存", null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!canEdit()) return;
            JSONObject saved = plans();
            String name = field.getText().toString().trim();
            if (!copy && name.equals(original)) {
                dialog.dismiss();
                return;
            }
            if (name.isEmpty() || BEST.equals(name) || saved.has(name)) {
                field.setError(name.isEmpty() ? "请输入规划名称" : "规划名称已存在");
                return;
            }
            put(saved, name, saved.optJSONObject(original));
            if (!copy) saved.remove(original);
            SharedPreferences.Editor edit = prefs.edit().putString(PRESETS, saved.toString());
            if (!copy && original.equals(active())) edit.putString(ACTIVE, name);
            edit.apply();
            dialog.dismiss();
            show(parent);
            renderPlans(parent, sheet, rows);
        });
    }

    private void deletePlan(LinearLayout parent, Dialog sheet, LinearLayout rows, String name) {
        if (!canEdit()) return;
        new AlertDialog.Builder(app).setTitle("删除规划")
                .setMessage("删除「" + name + "」？")
                .setNegativeButton("取消", null).setPositiveButton("删除", (dialog, which) -> {
                    if (!canEdit()) return;
                    JSONObject saved = plans();
                    saved.remove(name);
                    SharedPreferences.Editor edit = prefs.edit().putString(PRESETS, saved.toString());
                    if (name.equals(active())) {
                        ArrayList<String> remaining = planNames(saved);
                        writeActive(edit, saved, remaining.get(remaining.size() > 1 ? 1 : 0));
                    }
                    edit.apply();
                    show(parent);
                    renderPlans(parent, sheet, rows);
                }).show();
    }

    String[] catalog(int dept) {
        int level=desk.stationLevel(dept);
        return Arrays.stream(RecipeAccess.catalog(prefs, dept, bundled.get(dept)))
                .filter(name->StationLevel.allowed(prefs,dept,level,name)).toArray(String[]::new);
    }

    private boolean loadCatalog() {
        if (!bundled.isEmpty()) return true;

        try (Scanner scanner = new Scanner(app.getAssets().open("recipes.json"), "UTF-8")) {
            JSONObject source = new JSONObject(scanner.useDelimiter("\\A").next().replace("\uFEFF", ""));
            List<List<String>> options = new ArrayList<>();
            for (int dept = 0; dept < DEPARTMENTS.length; dept++) {
                JSONArray items = source.getJSONArray(DEPARTMENTS[dept]);
                if (items.length() == 0) throw new JSONException("Empty department");
                List<String> names = new ArrayList<>();
                for(int i=0;i<items.length();i++)names.add(items.getString(i));
                options.add(names);
            }
            bundled.addAll(options);
            return true;
        } catch (Exception e) {
            Toast.makeText(app, "配方目录读取失败", Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    private void selectRecipe(LinearLayout parent, int dept) {
        if (!canEdit() || !loadCatalog()) return;
        desk.ensureStrategyPrices();
        String current = prefs.getString("recipe" + dept, "");
        ArrayList<String> choices = new ArrayList<>();
        choices.add(NO_CRAFT);
        choices.add(RANKED);
        if (LEGACY_QUEUE.equals(current)) choices.add(LEGACY_QUEUE);
        RecipeSheet picker = new RecipeSheet(desk, dept, choices,
                current.isEmpty() ? NO_CRAFT : current, recipe -> {
                    if (!canEdit()) return;
                    updateProfile("recipes", "recipe", dept, recipe);
                    show(parent);
                });
        refreshRecipePicker = picker::refreshCatalog;
        picker.setOnDismissListener(dialog -> refreshRecipePicker = null);
        picker.show();
    }

    private void updateProfile(String field, String pref, int dept, String value) {
        JSONObject saved = plans();
        JSONObject current = saved.optJSONObject(active());
        if (current == null) return;
        put(current.optJSONArray(field), dept, value);
        prefs.edit().putString(PRESETS, saved.toString()).putString(pref + dept, value).apply();
    }

    private void toggleQueue(LinearLayout parent) {
        if (!canEdit() || !loadCatalog()) return;
        JSONObject saved=plans(), plan=saved.optJSONObject(active());
        if(plan==null)return;
        boolean enabling=!Production.enabled(plan);
        put(plan,"batchMode",enabling);
        if(enabling){
            for(int i=0;i<4;i++){
                if(plan.has("batch"+i))continue;
                Production.Queue q=new Production.Queue();
                String first=plan.optJSONArray("recipes").optString(i,"");
                if(!first.isEmpty() && !NO_CRAFT.equals(first) && !LEGACY_QUEUE.equals(first)){
                    String actual=desk.actualRecipe(i);
                    for(String item:catalog(i)){
                        if(!actual.isEmpty() && item.replace(" ","").equalsIgnoreCase(actual.replace(" ",""))){
                            first=item;break;
                        }
                    }
                    q.rows.add(new Production.Entry(first,1));
                }
                String previous=plan.optJSONArray("queues").optString(i,"");
                for(String candidate:previous.split("\\n")){
                    if(!candidate.isEmpty() && !NO_CRAFT.equals(candidate))q.rows.add(new Production.Entry(candidate,1));
                }
                saveRows(plan,i,q);
            }
        }
        SharedPreferences.Editor edit=prefs.edit().putString(PRESETS,saved.toString());
        writeActive(edit,saved,active());
        edit.apply();
        show(parent);
    }

    private void saveRows(JSONObject plan,int dept,Production.Queue queue){
        try{put(plan,"batch"+dept,queue.encode());}
        catch(JSONException ex){throw new IllegalStateException(ex);}
    }
    void updateQueue(int dept,Production.Queue queue){
        JSONObject saved=plans(), plan=saved.optJSONObject(active());
        if(!Production.enabled(plan))return;
        saveRows(plan,dept,queue);
        prefs.edit().putString(PRESETS,saved.toString()).putString("recipe"+dept,queue.recipe()).apply();
        desk.refreshStrategy();
    }
    private void openQueue(int dept){
        if(!canEdit() || !loadCatalog())return;
        desk.ensureStrategyPrices();
        queuePanel=new QueuePanel(desk,dept);
        queuePanel.dialog.setOnDismissListener(d->queuePanel=null);
        queuePanel.show();
    }
    Production.Queue queue(int dept){
        JSONObject plan=plans().optJSONObject(active());
        return Production.enabled(plan)?Production.Queue.read(plan,dept):new Production.Queue();
    }

    private LinearLayout dialogColumn() {
        LinearLayout box = desk.column();
        box.setPadding(desk.d(24), 0, desk.d(24), 0);
        return box;
    }

    private EditText dialogField() {
        EditText field = new EditText(app);
        field.setSingleLine(true);
        return field;
    }
}
