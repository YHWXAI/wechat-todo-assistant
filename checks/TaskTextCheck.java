package com.wechattodo.assistant;

public class TaskTextCheck {
    private static void eq(String actual,String expected){
        if(!expected.equals(actual))throw new AssertionError(actual+" != "+expected);
    }
    public static void main(String[] args){
        eq(TaskText.title("明天早上八点提醒我拿快递"),"拿快递");
        eq(TaskText.title("明天下午三点半，提醒我给客户发报价单。"),"给客户发报价单");
        eq(TaskText.title("麻烦你明天帮我量一下蓝色书架的尺寸，谢谢！"),"量蓝色书架的尺寸");
        eq(TaskText.title("下周一上午9点前提交周报"),"提交周报");
        eq(TaskText.title("蓝色样卡，记得带给小林"),"蓝色样卡，记得带给小林");
        eq(TaskText.title("买菜"),"买菜");
        eq(TaskText.title("请假申请交给主管"),"请假申请交给主管");
        eq(TaskText.title("下午茶订三杯"),"下午茶订三杯");
        eq(TaskText.title("不要发旧版报价单"),"不要发旧版报价单");
        eq(TaskText.title("如果下雨，记得带伞"),"如果下雨，记得带伞");
        eq(TaskText.title("  寄样品\n地址：测试路 1 号\n"),"寄样品");
        eq(TaskText.title("  "),"图片待办");
        eq(TaskText.title("🌱".repeat(60)),"🌱".repeat(27)+"…");
        eq(TaskText.editable("拿快递","明天早上八点提醒我拿快递"),"明天早上八点提醒我拿快递");
        eq(TaskText.editable("寄样品","地址和联系方式"),"寄样品\n地址和联系方式");
        eq(TaskText.editable("仅旧标题",""),"仅旧标题");
        eq(TaskText.editable("图片待办",""),"");
        eq(TaskText.editable(null,"  原文\n第二行  "),"  原文\n第二行  ");
        System.out.println("Task title and legacy text checks passed");
    }
}
