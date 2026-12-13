package com.edwinkarolczyk.edhome;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.ArrayList;
import java.util.HashSet;

/** Automatic closure is stricter than manual closure. No tasks, sessions or costs are edited. */
final class ProjectAutoClose {
    private ProjectAutoClose() {}

    // UNION, not UNION ALL: damaged hierarchies must not loop indefinitely.
    private static final String STATE_SQL =
        "WITH RECURSIVE tree(id) AS (SELECT id FROM projects WHERE id=? UNION "
        +"SELECT p.id FROM projects p JOIN tree ON p.parent_id=tree.id) "
        +"SELECT "
        +"EXISTS(SELECT 1 FROM tasks WHERE project_id IN (SELECT id FROM tree)),"
        +"EXISTS(SELECT 1 FROM tasks WHERE done=0 AND project_id IN (SELECT id FROM tree)),"
        +"(SELECT COUNT(*) FROM project_costs WHERE status='planned' "
            +"AND project_id IN (SELECT id FROM tree)),"
        +"(SELECT COUNT(*) FROM projects WHERE status!='done' AND id!=? "
            +"AND id IN (SELECT id FROM tree)),"
        +"EXISTS(SELECT 1 FROM project_task_work_sessions s JOIN tasks t ON t.id=s.task_id "
            +"WHERE s.ended_at IS NULL AND t.project_id IN (SELECT id FROM tree))";

    static final class State {
        final boolean worksComplete;
        final int plannedPurchases;
        final int openSubprojects;
        final boolean runningTimer;
        State(boolean worksComplete,int plannedPurchases,int openSubprojects,boolean runningTimer) {
            this.worksComplete=worksComplete;
            this.plannedPurchases=plannedPurchases;
            this.openSubprojects=openSubprojects;
            this.runningTimer=runningTimer;
        }
        boolean ready() {
            return worksComplete&&plannedPurchases==0&&openSubprojects==0&&!runningTimer;
        }
        String label(String status) {
            if("done".equals(status))return "Zakończony";
            if("paused".equals(status))return "Wstrzymany";
            return worksComplete?"Prace ukończone":"W trakcie";
        }
        String remaining() {
            ArrayList<String> items=new ArrayList<>();
            if(plannedPurchases>0)items.add("Zakupy do zrobienia: "+plannedPurchases);
            if(openSubprojects>0)items.add("Otwarte podprojekty: "+openSubprojects);
            if(runningTimer)items.add("Aktywny licznik");
            return android.text.TextUtils.join(" · ",items);
        }
    }

    static State state(SQLiteDatabase db,long id) {
        String key=Long.toString(id);
        try(Cursor c=db.rawQuery(STATE_SQL,new String[]{key,key})) {
            if(!c.moveToFirst())throw new IllegalStateException("Brak stanu projektu.");
            return new State(c.getInt(0)!=0&&c.getInt(1)==0,c.getInt(2),c.getInt(3),
                c.getInt(4)!=0);
        }
    }

    static void reconcileFrom(SQLiteDatabase db,Long id) {
        if(id==null)return;
        db.beginTransaction();
        try {
            reconcileChain(db,id);
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
    }

    private static void reconcileChain(SQLiteDatabase db,Long id) {
        HashSet<Long> seen=new HashSet<>();
        while(id!=null&&seen.add(id)) {
            ProjectStore.Project project=ProjectStore.find(db,id);
            if(project==null)break;
            if("active".equals(project.status)&&state(db,id).ready()) {
                ContentValues v=new ContentValues();
                v.put("status","done");
                db.update("projects",v,"id=? AND status='active'",
                    new String[]{Long.toString(id)});
            }
            id=project.parentId;
        }
    }

    /** At rollout, reconcile also the projects that were already finished before this update. */
    static void reconcileExisting(SQLiteDatabase db) {
        db.beginTransaction();
        try {
            ArrayList<Long> projects=new ArrayList<>();
            try(Cursor c=db.rawQuery("SELECT id FROM projects WHERE status='active'",null)) {
                while(c.moveToNext())projects.add(c.getLong(0));
            }
            for(Long id:projects)reconcileChain(db,id);
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
    }
}
