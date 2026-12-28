package com.andrerinas.openheadunit.utils

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.Intent
import android.os.Build
import android.view.Display
import com.qplay.app.DeviceDisplay

/**
 * 在自己应用内部「切屏」而不重建目标页 —— 移植自 DiPlay 的 `OwnScreenStart` 用法
 * （`CarPlayHostActivity.showDiPlayHome()` ↔ `DiPlayActivity.openProjection()`）。
 *
 * <p><b>为什么需要它</b>：投屏页和 QPlay 首页必须是**两个任务**（投屏页声明了独立的
 * {@code taskAffinity}），否则首页以 `singleTask` 启动时会把栈上的投屏页清掉 —— 那样每次从投屏
 * 页回首页再点图标，都是一次「销毁 + 重建 + 重新绑定 Surface」，画面要等关键帧，中间必然出现一段
 * 空白。带上 {@link Intent#FLAG_ACTIVITY_REORDER_TO_FRONT} 之后：
 * <ul>
 *   <li>目标页已存在 → **只被提到前台**（走 onNewIntent/onResume），实例与 Surface 都不重建；</li>
 *   <li>目标页不存在 → 正常创建，行为与普通 startActivity 一致。</li>
 * </ul>
 *
 * <p>另一个坑与 DiPlay 一致：某些车厂桌面（DiLink 卡片模式）会对这种跨任务启动抛
 * {@code IllegalArgumentException: There is no running activity in rootTask}，未捕获就会把整个 App
 * 带走。所以这里兜一次「用 Application context 新建任务」的重试，再失败只记日志、不抛出。
 */
object OwnScreenStart {

    private const val TAG = "QPlay/Screen"

    /**
     * @return true 表示已经成功发起跳转
     */
    fun start(activity: Activity, intent: Intent): Boolean {
        val screen = intent.component?.className?.substringAfterLast('.') ?: "screen"
        val displayId = DeviceDisplay.currentId(activity)
        val target = if (Build.VERSION.SDK_INT >= 26) displayId.toString() else "implicit"
        val route = "$TAG: ${activity.javaClass.simpleName} callerDisplayId=$displayId " +
            "target=$screen launchDisplayId=$target"
        val forward = Intent(intent).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        if (Build.VERSION.SDK_INT >= 29 && displayId != Display.DEFAULT_DISPLAY) {
            // Diagnostic only: the system still makes the final decision at startActivity.
            val allowed = try {
                activity.getSystemService(ActivityManager::class.java)
                    ?.isActivityStartAllowedOnDisplay(activity, displayId, forward)?.toString() ?: "unknown"
            } catch (error: RuntimeException) {
                "unknown(${error.javaClass.simpleName})"
            }
            AppLog.i("$route allowedOnDisplay=$allowed")
        }
        // Resolve once per switch. The application context on retry has no window of its own.
        val options = try {
            if (Build.VERSION.SDK_INT >= 26) {
                ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle()
            } else null
        } catch (error: RuntimeException) {
            AppLog.e("$route options failed: ${error.javaClass.simpleName}")
            return false
        }
        return try {
            if (options == null) activity.startActivity(forward)
            else activity.startActivity(forward, options)
            AppLog.i("$route activity launch requested")
            true
        } catch (refused: IllegalArgumentException) {
            AppLog.w("$route activity refused: ${refused.javaClass.simpleName}, retry NEW_TASK")
            try {
                val retry = Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (options == null) activity.applicationContext.startActivity(retry)
                else activity.applicationContext.startActivity(retry, options)
                AppLog.i("$route NEW_TASK launch requested")
                true
            } catch (again: RuntimeException) {
                AppLog.e("$route NEW_TASK failed: ${again.javaClass.simpleName}")
                false
            }
        } catch (denied: SecurityException) {
            // Never switch to an implicit/default display after a refusal. Avoid logging Intent data.
            val reason = if (denied.message?.contains("launchDisplayId") == true) "display" else "unknown"
            AppLog.e("$route activity failed: SecurityException reason=$reason")
            false
        } catch (other: RuntimeException) {
            AppLog.e("$route activity failed: ${other.javaClass.simpleName}")
            false
        }
    }

    fun logResumed(activity: Activity) {
        AppLog.i("$TAG: ${activity.javaClass.simpleName} resumed actualDisplayId=${DeviceDisplay.currentId(activity)} taskId=${activity.taskId}")
    }
}
