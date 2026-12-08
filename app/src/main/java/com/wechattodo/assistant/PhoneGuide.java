package com.wechattodo.assistant;

import java.util.Locale;

/** Vendor battery controls have no common read API. Never infer approval from opening Settings. */
record PhoneGuide(String name, String steps) {
    static PhoneGuide current() {
        return forDevice(android.os.Build.BRAND, android.os.Build.MANUFACTURER);
    }

    static PhoneGuide forDevice(String brand, String manufacturer) {
        String id = (brand + " " + manufacturer).toLowerCase(Locale.ROOT);
        if (id.contains("xiaomi") || id.contains("redmi") || id.contains("poco"))
            return new PhoneGuide("小米", "在应用信息中开启「自启动」，再将「省电策略」设为「无限制」，减少清理后台后漏提醒的情况。");
        if (id.contains("samsung"))
            return new PhoneGuide("三星", "在「电池」中选择「优化」。若仍有延迟，可改为「不受限制」，并检查应用是否在深度休眠列表中。");
        if (id.contains("huawei") || id.contains("honor"))
            return new PhoneGuide(id.contains("honor") ? "荣耀" : "华为", "在系统设置中找到「应用启动管理」，将刺猬待办改为手动管理，允许自启动和后台活动。");
        if (id.contains("oppo") || id.contains("oneplus") || id.contains("realme"))
            return new PhoneGuide(id.contains("oneplus") ? "一加" : id.contains("realme") ? "真我" : "OPPO",
                    "在「电池使用情况」中允许后台活动，并在系统自启动管理中允许刺猬待办自启动。");
        if (id.contains("vivo") || id.contains("iqoo"))
            return new PhoneGuide(id.contains("iqoo") ? "iQOO" : "vivo",
                    "在权限管理中允许自启动，并在电池的「后台耗电管理」中允许后台运行。");
        return new PhoneGuide("系统", "在应用信息的电池设置中允许后台运行。如有自启动管理，请允许刺猬待办自启动。");
    }
}
