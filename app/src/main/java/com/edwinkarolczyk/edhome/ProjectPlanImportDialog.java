package com.edwinkarolczyk.edhome;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.edhome.shared.ProjectPlanImport;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

final class ProjectPlanImportDialog {
    private final Activity host;
    private final String project;
    private final List<ProjectPlanImport.Row> rows;
    private final Set<String> taskKeys,costKeys;
    private final Consumer<List<ProjectPlanImport.Row>> commit;
    private final LinearLayout list;
    private final TextView summary;
    private final Button tasks,purchases;
    private boolean showTasks=true;

    ProjectPlanImportDialog(Activity host,String project,List<ProjectPlanImport.Row> rows,
            Set<String> taskKeys,Set<String> costKeys,Consumer<List<ProjectPlanImport.Row>> commit) {
        this.host=host;
        this.project=project;
        this.rows=rows;
        this.taskKeys=taskKeys;
        this.costKeys=costKeys;
        this.commit=commit;
        ProjectPlanImport.flagDuplicates(rows,taskKeys,costKeys,true);
        showTasks=rows.stream().anyMatch(x->x.task);
        LinearLayout root=column();
        root.setPadding(dp(16),dp(8),dp(16),0);
        root.addView(label("To tylko podgląd. Zakupy zostaną zapisane jako planowane.",14));
        LinearLayout tabs=new LinearLayout(host);
        tasks=new Button(host);
        purchases=new Button(host);
        tasks.setAllCaps(false);
        purchases.setAllCaps(false);
        for(Button tab:new Button[]{tasks,purchases})
            tabs.addView(tab,new LinearLayout.LayoutParams(0,-2,1));
        root.addView(tabs);
        summary=label("",13);
        root.addView(summary);
        ScrollView scroll=new ScrollView(host);
        list=column();
        scroll.addView(list);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,dp(300)));
        tasks.setOnClickListener(v->{showTasks=true;drawRows();});
        purchases.setOnClickListener(v->{showTasks=false;drawRows();});
        drawRows();
        AlertDialog dialog=new AlertDialog.Builder(host)
            .setTitle("Import planu · "+project)
            .setView(root)
            .setNegativeButton("Anuluj",null)
            .setPositiveButton("Dodaj do projektu",null)
            .create();
        dialog.setOnShowListener(ignored->dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            .setOnClickListener(v->{
                try {
                    List<ProjectPlanImport.Row> selected=ProjectPlanImport.checkedSelection(rows);
                    commit.accept(selected);
                    dialog.dismiss();
                }catch(RuntimeException error) {
                    message(error.getMessage()==null?"Nie zapisano importu.":error.getMessage());
                }
            }));
        dialog.show();
    }

    private void drawRows() {
        list.removeAllViews();
        long taskCount=rows.stream().filter(x->x.task).count();
        tasks.setText("Czynności ("+taskCount+")");
        purchases.setText("Zakupy ("+(rows.size()-taskCount)+")");
        tasks.setEnabled(!showTasks);
        purchases.setEnabled(showTasks);
        updateSummary();
        boolean any=false;
        for(ProjectPlanImport.Row row:rows) {
            if(row.task!=showTasks)continue;
            any=true;
            LinearLayout section=column();
            section.setPadding(0,dp(5),0,dp(6));
            CheckBox include=new CheckBox(host);
            include.setText(row.name().isEmpty()?"Wiersz "+row.line:row.name());
            include.setChecked(row.selected);
            section.addView(include);
            include.setOnCheckedChangeListener((btn,checked)->{
                row.selected=checked;updateSummary();
            });
            String error=row.error();
            String body=error!=null?"Popraw: "+error:row.task
                ?row.minutes()+" min"+(row.date().isEmpty()?" · bez terminu":" · "+row.date())
                :formatQty(row.quantity())+" "+row.unit()+" · "
                    +(row.hasPrice()?MoneyRules.format(row.price())+" / "+row.unit()
                        +" = "+MoneyRules.format(row.amount()):"Cena do ustalenia");
            if(row.duplicate)body+="\nMożliwy duplikat nazwy";
            if(!row.task&&!row.value(7).isEmpty())body+="\n"+row.value(7);
            section.addView(label(body,13));
            Button edit=new Button(host,null,android.R.attr.borderlessButtonStyle);
            edit.setAllCaps(false);
            edit.setText("Edytuj pozycję");
            edit.setOnClickListener(v->edit(row));
            section.addView(edit,new LinearLayout.LayoutParams(-2,-2));
            list.addView(section);
        }
        if(!any)list.addView(label("Brak pozycji w tej zakładce.",14));
    }

    private void edit(ProjectPlanImport.Row row) {
        String[] names={"","Nazwa","Termin (RRRR-MM-DD)","Czas w minutach",
            "Ilość","Jednostka","Cena za jednostkę (zł)","Notatka"};
        int[] columns=row.task?new int[]{1,2,3}:new int[]{1,4,5,6,7};
        LinearLayout entries=column();
        entries.setPadding(dp(16),0,dp(16),0);
        entries.addView(label(row.task?"Uzupełnij pola czynności. Pola zakupu z tego wiersza zostaną pominięte."
            :"Pusta cena oznacza „do ustalenia”. Pola czynności zostaną pominięte.",13));
        List<EditText> fields=new ArrayList<>();
        for(int column:columns) {
            TextView title=label(names[column],13);
            EditText field=new EditText(host);
            field.setId(View.generateViewId());
            title.setLabelFor(field.getId());
            field.setSingleLine(column!=7);
            field.setText(row.value(column));
            entries.addView(title);
            entries.addView(field);
            fields.add(field);
        }
        ScrollView scroll=new ScrollView(host);
        scroll.addView(entries);
        AlertDialog edit=new AlertDialog.Builder(host).setTitle("Wiersz "+row.line)
            .setView(scroll).setNegativeButton("Anuluj",null).setPositiveButton("Zapisz w podglądzie",null).create();
        edit.setOnShowListener(x->edit.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String[] before=row.fields.clone();
            Arrays.fill(row.fields,1,row.fields.length,"");
            for(int i=0;i<columns.length;i++)row.fields[columns[i]]=fields.get(i).getText().toString();
            String error=row.error();
            if(error!=null) {
                System.arraycopy(before,0,row.fields,0,before.length);
                message(error);return;
            }
            ProjectPlanImport.flagDuplicates(rows,taskKeys,costKeys,true);
            edit.dismiss();drawRows();
        }));
        edit.show();
    }

    private void updateSummary() {
        int tasks=0,purchases=0,unknown=0;
        long cost=0L;
        for(ProjectPlanImport.Row row:rows) {
            if(!row.selected)continue;
            if(row.task)tasks++;
            else {
                purchases++;
                if(row.error()==null&&row.hasPrice())cost+=row.amount();
                if(!row.hasPrice())unknown++;
            }
        }
        summary.setText("Wybrane: "+tasks+" czynności / "+purchases+" zakupów\n"
            +"Zakupy z podaną ceną: "+MoneyRules.format(cost)
            +(unknown>0?" · bez ceny: "+unknown:""));
    }

    private void message(String text) {
        new AlertDialog.Builder(host).setMessage(text).setPositiveButton("OK",null).show();
    }

    private int dp(int size) {return Math.round(size*host.getResources().getDisplayMetrics().density);}
    private static String formatQty(long milli) {
        return java.math.BigDecimal.valueOf(milli,3).stripTrailingZeros().toPlainString().replace('.',',');
    }
    private LinearLayout column() {
        LinearLayout box=new LinearLayout(host);box.setOrientation(LinearLayout.VERTICAL);return box;
    }
    private TextView label(String content,int size) {
        TextView row=new TextView(host);row.setText(content);row.setTextSize(size);return row;
    }
}
