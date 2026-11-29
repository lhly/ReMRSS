/*
 * Author: AntiOblivionis
 * QQ: 319641317
 * Github: https://github.com/GoldenglowSusie/
 * Bilibili: 罗德岛T0驭械术师澄闪
 * 
 * Chief Tester: 汐木泽
 * 
 * Co-developed with AI assistants:
 * - Cursor
 * - Claude-4.5-Sonnet
 * - GPT-5
 * - Gemini-2.5-Pro
 */

package top.zainzh.rearscreen;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.WindowManager;

/**
 * 专门用于点亮背屏的透明Activity
 * 参考 MiRearScreenNotification 的实现
 */
public class RearScreenWakeupActivity extends Activity {
    private static final String TAG = "RearScreenWakeup";
    
    
    
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        
        
        // 获取当前display
        int displayId = 0;
        displayId = getDisplay().getDisplayId();
        // 如果在主屏，什么都不做
        if (displayId == 0) {
            return;
        }
        
        // --- 以下代码只在背屏 (RearDisplay.isRear(displayId)) 执行 ---
        
        // 关键：在背屏时点亮屏幕并保持常亮
        getWindow().addFlags(
            WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON |
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON |
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
        );
        
        // 适配新API
        setShowWhenLocked(true);
        setTurnScreenOn(true);
        // 延迟关闭（给予足够时间点亮屏幕）
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            finish();
        }, 1000); // 1秒后关闭
    }
    
    @Override
    protected void onResume() {
        super.onResume();
        // 再次确保点亮
        setShowWhenLocked(true);
        setTurnScreenOn(true);
        getWindow().addFlags(
            WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON |
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON |
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
        );
    }
    
    @Override
    public void finish() {
        super.finish();
        // 禁用转场动画
        overridePendingTransition(0, 0);
    }
}

