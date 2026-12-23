package local.delta.aa14test;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;

public final class Sample extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        TextView label = new TextView(this);
        label.setText("启停测试 · 本页无游戏数据");
        label.setGravity(android.view.Gravity.CENTER);
        label.setTextSize(22);
        setContentView(label);
    }
}
