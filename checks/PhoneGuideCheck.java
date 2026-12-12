package com.wechattodo.assistant;

public class PhoneGuideCheck {
    private static void check(String brand, String maker, String expected, String step) {
        PhoneGuide guide = PhoneGuide.forDevice(brand, maker);
        if (!guide.name().equals(expected) || !guide.steps().contains(step))
            throw new AssertionError(brand + " " + maker + " " + guide);
    }
    public static void main(String[] args) {
        check("Redmi","Xiaomi","小米","自启动");
        check("POCO","","小米","无限制");
        check("Samsung","samsung","三星","不受限制");
        check("","SAMSUNG","三星","深度休眠");
        check("HONOR","HUAWEI","荣耀","手动管理");
        check("HUAWEI","","华为","后台活动");
        check("OnePlus","OPPO","一加","自启动");
        check("realme","OPPO","真我","后台活动");
        check("OPPO","","OPPO","电池");
        check("iQOO","vivo","iQOO","自启动");
        check("vivo","","vivo","后台耗电");
        check("Pixel","Google","系统","后台运行");
        check("","","系统","后台运行");
        System.out.println("13 brand and fallback checks passed");
    }
}
