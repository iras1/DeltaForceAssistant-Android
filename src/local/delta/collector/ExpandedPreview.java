package local.delta.collector;

import android.app.Dialog;
import android.graphics.Color;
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
        Stage(Main app) { super(app); addView(texture); }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec);
            int height = MeasureSpec.getSize(heightSpec);
            setMeasuredDimension(width, height);
            int frameWidth = Math.min(width, height * Main.W / Main.H);
            int frameHeight = Math.min(height, width * Main.H / Main.W);
            texture.measure(MeasureSpec.makeMeasureSpec(frameWidth, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(frameHeight, MeasureSpec.EXACTLY));
        }

        @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            int width = right - left;
            int height = bottom - top;
            int frameWidth = texture.getMeasuredWidth();
            int frameHeight = texture.getMeasuredHeight();
            int frameX = (width - frameWidth) / 2;
            int frameY = (height - frameHeight) / 2;
            texture.layout(frameX, frameY, frameX + frameWidth, frameY + frameHeight);

        }
    }
}
