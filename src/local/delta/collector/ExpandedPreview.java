package local.delta.collector;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.widget.ImageButton;
import android.view.TextureView;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;

final class ExpandedPreview {
    final TextureView texture;
    private final Dialog dialog;

    ExpandedPreview(Main app) {
        dialog = new Dialog(app, android.R.style.Theme_Material_NoActionBar) {
            @Override public void onWindowFocusChanged(boolean hasFocus) {
                super.onWindowFocusChanged(hasFocus);
                if (hasFocus) hideBars();
            }
        };
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(false);

        texture = new TextureView(app);
        texture.setOpaque(true);
        texture.setSurfaceTextureListener(app.previewListener());
        texture.setOnTouchListener((view, event) -> app.touch(view, event));

        Stage stage = new Stage(app);
        ViewGroup root = new ViewGroup(app) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int width = MeasureSpec.getSize(widthSpec);
                int height = MeasureSpec.getSize(heightSpec);
                setMeasuredDimension(width, height);
                stage.rotated = height > width;
                stage.measure(MeasureSpec.makeMeasureSpec(Math.max(width, height), MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(Math.min(width, height), MeasureSpec.EXACTLY));
            }

            @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
                int width = right - left;
                int height = bottom - top;
                int stageWidth = stage.getMeasuredWidth();
                int stageHeight = stage.getMeasuredHeight();
                int stageX = (width - stageWidth) / 2;
                int stageY = (height - stageHeight) / 2;
                stage.layout(stageX, stageY, stageX + stageWidth, stageY + stageHeight);
                // Android dispatches touches through the inverse of this view rotation.
                stage.setRotation(height > width ? 90 : 0);
            }
        };
        root.setBackgroundColor(Color.BLACK);
        root.setClipChildren(false);
        root.addView(stage);
        dialog.setContentView(root);
        dialog.setOnDismissListener(ignored -> {Diagnostics.event("preview.fullscreen.exit");app.updatePreviewTarget();});
    }

    void show() {
        if (dialog.isShowing()) return;
        Diagnostics.event("preview.fullscreen.enter");dialog.show();
        dialog.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
        hideBars();
    }

    void dismiss() {
        dialog.dismiss();
    }

    boolean isShowing() {
        return dialog.isShowing();
    }

    private void hideBars() {
        Window window = dialog.getWindow();
        window.setDecorFitsSystemWindows(false);
        WindowInsetsController controller = window.getInsetsController();
        if (controller == null) return;
        controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        controller.hide(WindowInsets.Type.systemBars());
    }

    private final class Stage extends ViewGroup {
        private final ImageButton exit;
        private final int target, gap;
        private int edge, topGap;
        private boolean rotated;
        private Insets safe = Insets.NONE;

        Stage(Main app) {
            super(app);
            addView(texture);
            target = app.dp(48);
            gap = app.dp(8);
            Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
            stroke.setColor(Color.WHITE);
            stroke.setStrokeWidth(app.dp(2));
            stroke.setStrokeCap(Paint.Cap.ROUND);
            exit = new ImageButton(app) {
                @Override protected void onDraw(Canvas canvas) {
                    float x = getWidth() / 2f, y = getHeight() / 2f, r = getWidth() / 6f;
                    canvas.drawLine(x-r, y-r, x+r, y+r, stroke);
                    canvas.drawLine(x+r, y-r, x-r, y+r, stroke);
                }
            };
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(0xff24272b);
            circle.setStroke(app.dp(1), 0x38ffffff);
            exit.setBackground(new RippleDrawable(ColorStateList.valueOf(0x46ffffff), circle, null));
            exit.setContentDescription("退出放大虚拟屏");
            exit.setOnClickListener(v -> dismiss());
            addView(exit);
            setOnApplyWindowInsetsListener((v, insets) -> {
                Insets next = insets.getInsets(WindowInsets.Type.systemGestures()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.navigationBars());
                if (!safe.equals(next)) {
                    safe = next;
                    requestLayout();
                }
                return insets;
            });
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec);
            int height = MeasureSpec.getSize(heightSpec);
            setMeasuredDimension(width, height);
            // In portrait the logical top-right corner rotates to the bottom-right.
            int size = Math.min(target, Math.min(height, width / 3));
            edge = Math.min(width / 4, gap + (rotated ? safe.bottom : safe.right));
            topGap = Math.min(height - size, gap + (rotated ? safe.right : safe.top));
            exit.measure(MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY));
            int available = Math.max(1, width - edge - size - gap);
            int frameWidth = Math.min(available, height * Main.W / Main.H);
            int frameHeight = Math.min(height, available * Main.H / Main.W);
            texture.measure(MeasureSpec.makeMeasureSpec(frameWidth, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(frameHeight, MeasureSpec.EXACTLY));
        }

        @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            int width = right - left;
            int height = bottom - top;
            int frameWidth = texture.getMeasuredWidth();
            int frameHeight = texture.getMeasuredHeight();
            int buttonX = width - edge - exit.getMeasuredWidth();
            exit.layout(buttonX, topGap, width - edge, topGap + exit.getMeasuredHeight());
            // Prefer the existing side bar, then shift before scaling down.
            int frameX = Math.max(0, Math.min((width - frameWidth) / 2, buttonX - gap - frameWidth));
            int frameY = (height - frameHeight) / 2;
            texture.layout(frameX, frameY, frameX + frameWidth, frameY + frameHeight);

        }
    }
}
