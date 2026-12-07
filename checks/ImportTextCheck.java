package com.wechattodo.assistant;
public class ImportTextCheck {
    static int count;
    static void eq(Object a,Object b){if(!a.equals(b))throw new AssertionError(a+" != "+b);count++;}
    public static void main(String[] args){
        String[][] cases={
            {"春季包装设计\n试试浅色纸张，保留植物原本的纹理。","春季包装设计","灵感"},
            {"明天下午三点，麻烦你帮我核对一下客户报价单，核对后发我一份。","核对客户报价单","工作"},
            {"公司名称：示例\n纳税人识别号：123\n\n邮箱：a@example.com","公司开票信息","工作"},
            {"  【项目清单】  \r\n\r\n   ① 礼盒\t② 样品！  \n","项目清单","工作"},
            {"长文测试\n"+"正文🌱<&>。\n".repeat(900),"长文测试","未分类"},
            {"收件人：小张\n地址：杭州","收货信息","生活"},
            {"https://example.org","保存的链接","未分类"},
            {"去药店取药","去药店取药","生活"}};
        for(String[] c:cases){
            ImportText x=new ImportText(c[0],null);
            eq(x.title(),c[1]);eq(ImportText.category(x.title()+x.body(),false),c[2]);eq(x.body(),c[0]);
        }
        eq(new ImportText("正文","分享主题").title(),"分享主题");
        eq(ImportText.category("试试新的包装设计",true),"工作");
        eq(ImportText.category("买菜",true),"日常");
        System.out.println(count+" assertions passed");
    }
}
