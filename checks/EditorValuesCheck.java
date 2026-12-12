package com.wechattodo.assistant;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static com.wechattodo.assistant.EditorValues.Plan;
import static com.wechattodo.assistant.EditorValues.Text;

public final class EditorValuesCheck {
    private static Plan plan(int kind,int mask,int month,int day,long target,long seconds){
        return new Plan("周会",seconds,target,9,30,kind,mask,month,day,LocalDate.of(2026,12,12),null,List.of());
    }

    public static void main(String[] args){
        List<String> photos=new ArrayList<>(List.of("one"));
        Text initial=new Text("标题","正文","工作",false,null,photos);
        photos.add("two");
        assert !initial.equals(new Text("标题","正文","工作",false,null,photos));
        photos.remove("two");
        assert initial.equals(new Text("标题","正文","工作",false,null,photos));
        assert !initial.equals(new Text("标题","正文","工作",true,null,photos));
        assert !initial.equals(new Text("标题","正文","生活",false,null,photos));
        assert !initial.equals(new Text("标题","正文","工作",false,1234L,photos));
        assert !initial.equals(new Text("标题","正文改动","工作",false,null,photos));
        assert !initial.equals(new Text("新标题","正文","工作",false,null,photos));
        assert plan(0,31,12,31,0,1500).equals(plan(0,12,1,2,0,1500));
        assert !plan(1,31,1,1,0,1500).equals(plan(1,1,1,1,0,1500));
        assert !plan(2,31,1,31,0,1500).equals(plan(2,31,1,0,0,1500));
        assert !plan(3,31,4,1,0,1500).equals(plan(3,31,5,1,0,1500));
        assert !plan(0,31,1,1,0,1500).equals(plan(0,31,1,1,0,1501));
        assert plan(0,31,1,1,123456789L,1500).equals(plan(0,31,1,1,123456789L,1490));
        assert !plan(0,31,1,1,123456789L,1500).equals(plan(0,31,1,1,123456790L,1500));
        System.out.println("Editor snapshots passed");
    }
}
