package com.wechattodo.assistant;

public class NotePreviewCheck {
    private static void check(String title,String body,String expected) {
        var note = new NoteStore.Note(1,title,body,"生活",false,0);
        if (!expected.equals(note.preview()) || !body.equals(note.body())) {
            throw new AssertionError("Unexpected preview: "+note.preview());
        }
    }

    public static void main(String[] args) {
        check("买菜","买菜","");
        check("地址","   地址\r\n \r\n  西湖区前台  ","西湖区前台");
        check("标题","标题\n正文\n更多内容","正文");
        check("标题","标题不完全一致","标题不完全一致");
        check("设计","\n设计\n设计","设计");
        check("图片笔记","","");
        check("📌","  📌  ","");
        System.out.println("Note preview checks passed");
    }
}
