package local.delta.collector;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.text.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.text.Normalizer;
import java.util.*;
import java.util.function.Consumer;

/** Search a single station. Filtered positions always resolve back to the original list. */
final class RecipeSheet extends Dialog {
    private final Console desk;
    private final StrategyPanel strategy;
    private final int dept, specials;
    private final String selected;
    private final List<String> choices;
    private final List<String> labels;
    private final List<Integer> matches = new ArrayList<>();
    private final EditText field;
    private final ListView list;
    private final LinearLayout body;
    private final TextView count;
    private final Rows rows = new Rows();
    private final int slop;
    private int enabledCount;
    private float startX, startY;
    private boolean canDrag, dragging;

    RecipeSheet(Console desk,StrategyPanel strategy,int dept, List<String> options, String selected,
                Consumer<String> pick) {
        super(desk.app);
        this.desk = desk;
        this.strategy=strategy;
        this.dept = dept;
        this.choices = new ArrayList<>(options);
        this.labels = new ArrayList<>();
        this.selected = selected;
        this.specials = options.size();
        slop = ViewConfiguration.get(desk.app).getScaledTouchSlop();
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setCanceledOnTouchOutside(true);
        body = desk.column();
        body.setBackground(desk.shape(desk.surface, 18));
        body.setPadding(d(16), d(9), d(16), d(6));
        View handle = new View(desk.app);
        handle.setBackground(desk.shape(desk.line, 2));
        LinearLayout.LayoutParams bar = new LinearLayout.LayoutParams(d(38), d(4));
        bar.gravity = Gravity.CENTER_HORIZONTAL;
        body.addView(handle, bar);
        LinearLayout header = desk.row(body);
        TextView title = desk.strong(header, Main.DEPT[dept], 20, desk.ink);
        TextView level = desk.label(header, "Lv." + StationLevel.current(strategy.prefs,dept), 13, desk.muted);
        level.setPadding(d(8),0,d(6),0);
        int width = d(desk.app.getResources().getConfiguration().screenWidthDp);
        float required = title.getPaint().measureText(Main.DEPT[dept])
                + level.getPaint().measureText("Lv.3  999 项匹配") + d(32+14+44);
        if (width < required) {
            header.addView(new View(desk.app),new LinearLayout.LayoutParams(0,1,1));
            count = desk.label(body,"",13,desk.muted);
        } else count = desk.flex(header, "", 13, desk.muted);
        count.setGravity(Gravity.END);
        ImageView close = control(header, "关闭", this::dismiss);
        close.setPadding(d(12),d(12),d(4),d(12));
        desk.gap(body, 5);
        LinearLayout search = desk.row(body);
        search.setBackground(desk.shape(desk.soft, 12));
        search.setPadding(d(13),0,d(2),0);
        desk.symbol(search, "search", desk.muted, 19);
        field = new EditText(desk.app);
        field.setBackground(null);
        field.setPadding(d(9),d(9),0,d(9));
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        field.setTextSize(15);
        field.setTextColor(desk.ink);
        field.setHintTextColor(desk.muted);
        field.setHint("搜索物品名称或数字");
        field.setMinimumHeight(d(46));
        search.addView(field, new LinearLayout.LayoutParams(0, -2, 1));
        ImageView clear = control(search, "清空搜索", () -> field.setText(""));
        clear.setVisibility(View.GONE);
        field.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            hideKeyboard();
            return true;
        });
        desk.gap(body, 8);
        list = new ListView(desk.app);
        list.setDivider(null);
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        list.setAdapter(rows);
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (!rows.isEnabled(position)) return;
            int index = matches.get(position);
            dismiss();
            pick.accept(choices.get(index));
        });
        body.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView empty = desk.label(null, "没有匹配的物品，试试其他关键词", 14, desk.muted);
        empty.setGravity(Gravity.CENTER);
        body.addView(empty, new LinearLayout.LayoutParams(-1, 0, 1));
        list.setEmptyView(empty);
        field.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable s) {
                clear.setVisibility(s.length() == 0 ? View.GONE : View.VISIBLE);
                refresh();
                list.setSelection(0);
            }
        });
        setContentView(body);
        Window window = getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setGravity(Gravity.BOTTOM);
        window.setDimAmount(0.38f);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        int height = desk.app.getWindow().getDecorView().getHeight();
        window.setLayout(-1, Math.max(d(320), Math.round(height * 0.54f)));
        refreshCatalog();
    }

    void refreshCatalog() {
        choices.subList(specials, choices.size()).clear();
        choices.addAll(Arrays.asList(strategy.catalog(dept)));
        labels.clear();
        labels.addAll(choices);
        labels.set(specials == 1 ? 0 : 1, strategy.rankedLabel(dept));
        refresh();
    }

    private int d(int dp) { return desk.d(dp); }

    private ImageView control(LinearLayout parent, String description, Runnable click) {
        ImageView view = desk.symbol(parent, "close", desk.muted, 44);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        view.setPadding(d(12),d(12),d(12),d(12));
        view.setContentDescription(description);
        desk.press(view, Color.TRANSPARENT, 22);
        view.setOnClickListener(v -> click.run());
        return view;
    }

    private void hideKeyboard() {
        desk.app.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(field.getWindowToken(), 0);
    }

    @Override public void show() {
        super.show();
        if (specials == 1) {
            body.setTranslationX(desk.app.getWindow().getDecorView().getWidth());
            body.animate().translationX(0).setDuration(220).start();
        } else {
            body.setTranslationY(getWindow().getAttributes().height);
            body.animate().translationY(0).setDuration(220).start();
        }
    }

    @Override public void dismiss() {
        if (isShowing()) hideKeyboard();
        super.dismiss();
    }

    // Let ListView handle normal scrolling. A downward drag from the header or first row
    // takes over only after passing touch slop, cancelling the underlying tap.
    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        float dy = event.getRawY() - startY;
        if (action == MotionEvent.ACTION_DOWN) {
            startX = event.getRawX();
            startY = event.getRawY();
            int[] pos = new int[2];
            list.getLocationOnScreen(pos);
            canDrag = startY < pos[1] || !list.canScrollVertically(-1);
            dragging = false;
        } else if (action == MotionEvent.ACTION_MOVE && canDrag) {
            if (!dragging && (dy < -slop || Math.abs(event.getRawX() - startX) > Math.max(slop, dy))) canDrag = false;
            if (canDrag && !dragging && dy > slop) {
                MotionEvent cancel = MotionEvent.obtain(event);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
                body.animate().cancel();
                dragging = true;
            }
            if (dragging) body.setTranslationY(Math.max(0,dy));
        } else if (dragging && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
            dragging = false;
            if (action == MotionEvent.ACTION_UP && dy > d(76)) {
                body.animate().translationY(body.getHeight()).setDuration(140).withEndAction(this::dismiss).start();
            } else body.animate().translationY(0).setDuration(140).start();
            return true;
        }
        return dragging || super.dispatchTouchEvent(event);
    }

    private static String key(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
                .replaceAll("\\p{Cf}", "").replace('×','x').trim();
    }

    private static boolean matches(String label, String[] terms) {
        String name = key(label).replaceAll("\\s+", "");
        for (String term : terms) {
            if (name.contains(term)) continue;
            if (TextUtils.isDigitsOnly(term) && name.replace(".", "").contains(term)) continue;
            return false;
        }
        return true;
    }

    void refresh() {
        String query = key(field.getText().toString());
        String[] terms = query.split("\\s+");
        matches.clear();
        int recipes = 0;
        for (int i = 0; i < labels.size(); i++) {
            if (query.isEmpty() || matches(labels.get(i), terms)) {
                matches.add(i);
                if (i >= specials) recipes++;
            }
        }
        enabledCount = RecipeAccess.moveBlockedLast(strategy.prefs, Console.configuredPackage(strategy.prefs),
                StationLevel.current(strategy.prefs,dept), dept, labels, specials, matches);
        count.setText(query.isEmpty() ? recipes + " 件物品" : matches.size() + " 项匹配");
        rows.notifyDataSetChanged();
    }

    private final class Rows extends BaseAdapter {
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int pos) { return pos >= 0 && pos < enabledCount; }
        public int getCount() { return matches.size(); }
        public String getItem(int pos) { return labels.get(matches.get(pos)); }
        public long getItemId(int pos) { return matches.get(pos); }

        public View getView(int position, View reused, ViewGroup parent) {
            LinearLayout row = (LinearLayout) reused;
            if (row == null) {
                row = new LinearLayout(desk.app);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(d(9), d(7), d(12), d(7));
                row.setMinimumHeight(d(56));
                row.addView(new ItemIcon(desk), d(38), d(38));
                TextView text = desk.flex(row, "", 15, desk.ink);
                text.setPadding(d(12), 0, d(6), 0);
                desk.symbol(row, "check", desk.accent, 21);
            }
            int index = matches.get(position);
            boolean enabled = isEnabled(position);
            boolean chosen = enabled && choices.get(index).equals(selected);
            row.setEnabled(enabled);
            String name = getItem(position);
            String image = name, fallback = Ui.STATION_ICONS[dept];
            if (index < specials) {
                boolean ranked = index == 1 || specials == 1;
                fallback = ranked ? "chart" : index == 0 ? "stop" : "task";
                image = ranked ? desk.bestRecipe(strategy.prefs,dept) : "";
            }
            ((ItemIcon) row.getChildAt(0)).bind(dept, image, fallback);
            TextView text = (TextView) row.getChildAt(1);
            String materials=desk.app.gameData().season.recipes.get(dept).get(name);
            String caption=enabled?name:name+"（"+RecipeAccess.BLOCKED+"）";
            text.setText(materials==null || materials.isEmpty()?caption:
                    caption+"\n"+materials.replace("*"," × ").replace(",","、"));
            int gray = desk.dark ? 0xffaaaaaa : 0xff757575;
            text.setTextColor(!enabled ? gray : chosen ? desk.accent : desk.ink);
            row.getChildAt(2).setVisibility(chosen ? View.VISIBLE : View.INVISIBLE);
            desk.press(row,chosen ? desk.tint : Color.TRANSPARENT,10);
            return row;
        }
    }
}
