package io.github.mangi.eta.agent.inspect

import android.content.Context
import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * 原生 libeta_inspect.so 自校准锚点对象。
 *
 * native 端在目标进程（校准阶段为 Eta 自身进程）堆内按类名 / [STATIC_MAGIC] 定位本对象，
 * 读取下列各字段在 ART 中的真实位置，从而反推 ArtField / ArtMethod / 数组 / 字符串 / 压缩引用等内部布局。
 * 因此：字段名、字段类型、常量值必须与 native 期望逐一对齐，且整个类必须被 R8 保留（见 proguard-rules.pro）。
 */
class AppInspectCalibrationProbe(context: Context) {
    val magicA: Long = 4995689764168291152L
    val magicB: Long = 3545512911176085815L
    val sentinelInt: Int = 324478056
    val sentinelStr: String = "ETA_INSPECT_CALIB_ASCII_OK"
    val sentinelUtf16: String = "透视校准中文OK"
    val sentinelArr: Array<String> = arrayOf("ETA_ARR_0", "ETA_ARR_1")
    val probeClassName: String = AppInspectCalibrationProbe::class.java.name
    val windowManager: Any? = context.getSystemService("window")
    val windowManagerGlobal: Any? = resolveWindowManagerGlobal(context)

    companion object {
        const val STATIC_MAGIC: Long = 6004496033453912113L

        private fun resolveWindowManagerGlobal(context: Context): Any? {
            runCatching {
                val clazz = Class.forName("android.view.WindowManagerGlobal")
                val method: Method = clazz.getDeclaredMethod("getInstance")
                method.isAccessible = true
                val instance = method.invoke(null)
                if (instance != null) return instance
            }
            runCatching {
                val service = context.getSystemService("window")
                if (service != null) {
                    val field: Field = service.javaClass.getDeclaredField("mGlobal")
                    field.isAccessible = true
                    return field.get(service)
                }
            }
            return null
        }
    }
}
