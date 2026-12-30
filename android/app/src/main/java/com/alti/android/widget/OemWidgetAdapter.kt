package com.alti.android.widget

import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import java.util.Locale

enum class DeviceOemFamily(val displayName: String) {
    COLOR_OS("OPPO / 一加 / 真我 (ColorOS)"),
    HYPER_OS("小米 / Redmi (澎湃 OS / MIUI)"),
    ORIGIN_OS("vivo / iQOO (OriginOS)"),
    HARMONY_MAGIC_OS("华为 / 荣耀 (HarmonyOS / MagicOS)"),
    ONE_UI("三星 (One UI)"),
    STANDARD_ANDROID("Android 标准桌面")
}

data class OemWidgetGuide(
    val family: DeviceOemFamily,
    val summary: String,
    val manualPath: String,
    val permissionButtonLabel: String?,
    val supportsDirectAndroidWidgetPicker: Boolean
)

/**
 * 全主流安卓厂商小组件适配层：
 * 覆盖 OPPO/一加/真我 (ColorOS)、小米/Redmi (HyperOS/MIUI)、vivo/iQOO (OriginOS)、
 * 华为/荣耀 (HarmonyOS/MagicOS)、三星 (One UI) 与原生 Android。
 */
object OemWidgetAdapter {

    fun detectFamily(
        manufacturer: String = Build.MANUFACTURER,
        brand: String = Build.BRAND
    ): DeviceOemFamily {
        val id = "${manufacturer.lowercase(Locale.ROOT)} ${brand.lowercase(Locale.ROOT)}"
        return when {
            id.contains("oppo") || id.contains("oneplus") || id.contains("realme") ->
                DeviceOemFamily.COLOR_OS
            id.contains("xiaomi") || id.contains("redmi") || id.contains("poco") ->
                DeviceOemFamily.HYPER_OS
            id.contains("vivo") || id.contains("iqoo") ->
                DeviceOemFamily.ORIGIN_OS
            id.contains("huawei") || id.contains("honor") ->
                DeviceOemFamily.HARMONY_MAGIC_OS
            id.contains("samsung") ->
                DeviceOemFamily.ONE_UI
            else ->
                DeviceOemFamily.STANDARD_ANDROID
        }
    }

    fun guideFor(family: DeviceOemFamily = detectFamily()): OemWidgetGuide {
        return when (family) {
            DeviceOemFamily.COLOR_OS -> OemWidgetGuide(
                family = family,
                summary = "添加到桌面后平时不耗电，轻点右上角即可更新海拔。如果一键添加没有弹出确认框，可以直接打开系统的「原生小组件」列表添加。",
                manualPath = "手动添加：双指捏合桌面 → 点左上角「+」→ 滑到底部「原生小组件 / 插件」→ 海拔",
                permissionButtonLabel = "去开启「创建桌面快捷方式」权限",
                supportsDirectAndroidWidgetPicker = true
            )

            DeviceOemFamily.HYPER_OS -> OemWidgetGuide(
                family = family,
                summary = "添加到桌面后平时不耗电，轻点右上角即可更新海拔。小米手机需先开启「桌面快捷方式」权限，才能一键添加到桌面。",
                manualPath = "手动添加：双指捏合桌面 → 添加小部件 → 顶部「全部」→ 底部「安卓小部件」→ 海拔",
                permissionButtonLabel = "去开启「桌面快捷方式」权限",
                supportsDirectAndroidWidgetPicker = false
            )

            DeviceOemFamily.ORIGIN_OS -> OemWidgetGuide(
                family = family,
                summary = "添加到桌面后平时不耗电，轻点右上角即可更新海拔。如果一键添加没有反应，可在桌面「原子组件」最底部找到「海拔」手动添加。",
                manualPath = "手动添加：双指捏合桌面 → 原子组件 → 滑到底部「安卓小组件 / 经典微件」→ 海拔",
                permissionButtonLabel = "检查「桌面快捷方式」权限",
                supportsDirectAndroidWidgetPicker = false
            )

            DeviceOemFamily.HARMONY_MAGIC_OS -> OemWidgetGuide(
                family = family,
                summary = "添加到桌面后平时不耗电，轻点右上角即可更新海拔。添加前请先确认当前桌面页面留有 2×2 空位。",
                manualPath = "手动添加：双指捏合桌面 → 服务卡片 → 底部「窗口小工具」→ 海拔",
                permissionButtonLabel = "检查「创建桌面快捷方式」权限",
                supportsDirectAndroidWidgetPicker = false
            )

            DeviceOemFamily.ONE_UI -> OemWidgetGuide(
                family = family,
                summary = "添加到桌面后平时不耗电，轻点右上角即可更新海拔。点击下方按钮并在系统弹窗中确认即可。",
                manualPath = "手动添加：长按桌面空白处 → 小组件 → 搜索「海拔」拖到桌面",
                permissionButtonLabel = null,
                supportsDirectAndroidWidgetPicker = false
            )

            DeviceOemFamily.STANDARD_ANDROID -> OemWidgetGuide(
                family = family,
                summary = "添加到桌面后平时不耗电，轻点右上角即可更新海拔。点击下方按钮并在系统弹窗中确认即可。",
                manualPath = "手动添加：长按桌面空白处 → 小组件 → 找到「海拔」拖到桌面",
                permissionButtonLabel = null,
                supportsDirectAndroidWidgetPicker = false
            )
        }
    }

    /**
     * 仅在小米 MIUI / HyperOS 上检测专属 AppOp「桌面快捷方式」(OP_INSTALL_SHORTCUT = 10017)。
     * 其余厂商返回 null（避免误判）。
     */
    fun checkShortcutPermissionIfSupported(context: Context): Boolean? {
        if (detectFamily() != DeviceOemFamily.HYPER_OS) return null
        return runCatching {
            val ops = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
                ?: return@runCatching null
            val method = AppOpsManager::class.java.getMethod(
                "checkOpNoThrow",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                String::class.java
            )
            val mode = method.invoke(ops, 10017, Process.myUid(), context.packageName) as? Int
            when (mode) {
                AppOpsManager.MODE_ALLOWED -> true
                AppOpsManager.MODE_IGNORED, AppOpsManager.MODE_ERRORED, 5 -> false
                else -> null
            }
        }.getOrNull()
    }

    /**
     * ColorOS（OPPO / 一加 / 真我）专属直达：绕过「卡片中心」，直接唤起系统桌面的原生 Android 小组件抽屉。
     */
    fun openColorOsAndroidWidgetPicker(context: Context): Boolean {
        val candidates = listOf(
            Intent().apply {
                component = ComponentName("com.android.launcher", "com.android.launcher.Launcher")
                putExtra("state", "ToggleBar_widget")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent().apply {
                component = ComponentName("com.oppo.launcher", "com.oppo.launcher.Launcher")
                putExtra("state", "ToggleBar_widget")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
        for (intent in candidates) {
            val launched = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (launched) return true
        }
        return false
    }

    /**
     * 按当前机型打开最贴近「创建桌面快捷方式 / 权限管理」的系统设置页，统一兜底到标准应用详情页。
     */
    fun openAppPermissionSettings(context: Context) {
        val pkg = context.packageName
        val oemIntents = when (detectFamily()) {
            DeviceOemFamily.HYPER_OS -> listOf(
                Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                    putExtra("extra_pkgname", pkg)
                }
            )

            DeviceOemFamily.COLOR_OS -> listOf(
                Intent("com.coloros.safecenter.permission.PermissionTopActivity").apply {
                    putExtra("packageName", pkg)
                },
                Intent().apply {
                    component = ComponentName(
                        "com.oplus.securitypermission",
                        "com.oplus.securitypermission.permission.PermissionGroupsActivity"
                    )
                    putExtra("packageName", pkg)
                },
                Intent().apply {
                    component = ComponentName(
                        "com.coloros.securitypermission",
                        "com.coloros.securitypermission.permission.PermissionGroupsActivity"
                    )
                    putExtra("packageName", pkg)
                }
            )

            DeviceOemFamily.ORIGIN_OS -> listOf(
                Intent().apply {
                    component = ComponentName(
                        "com.iqoo.secure",
                        "com.iqoo.secure.safeguard.SoftPermissionDetailActivity"
                    )
                    putExtra("packagename", pkg)
                }
            )

            else -> emptyList()
        }

        for (intent in oemIntents) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val opened = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (opened) return
        }

        val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", pkg, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(fallback) }
    }
}
