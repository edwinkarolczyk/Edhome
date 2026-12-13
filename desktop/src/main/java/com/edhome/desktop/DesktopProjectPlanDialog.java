package com.edhome.desktop;

import com.edhome.shared.ProjectPlanImport;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.Window;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.LongFunction;
import java.util.stream.Collectors;
import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableCellEditor;

final class DesktopProjectPlanDialog {
    private final List<ProjectPlanImport.Row> rows;
    private final Set<String> taskKeys,costKeys;
    private final JDialog dialog;
    private final LongFunction<String> money;
    private final JLabel summary=new JLabel();
    private final JTabbedPane tabs=new JTabbedPane();
    private final JTable tasks,purchases;

    DesktopProjectPlanDialog(Window owner,String project,List<ProjectPlanImport.Row> rows,
            Set<String> taskKeys,Set<String> costKeys,LongFunction<String> money,
            Consumer<List<ProjectPlanImport.Row>> commit) {
        this.rows=rows;
        this.taskKeys=taskKeys;
        this.costKeys=costKeys;
        this.money=money;
        ProjectPlanImport.flagDuplicates(rows,taskKeys,costKeys,true);
        dialog=new JDialog(owner,"Import planu · "+project,java.awt.Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        JPanel box=new JPanel(new BorderLayout(8,8));
        box.setBorder(BorderFactory.createEmptyBorder(10,12,10,12));
        box.add(new JLabel("To tylko podgląd. Zakupy trafią do projektu jako planowane."),BorderLayout.NORTH);
        tasks=addTab(true,"Czynności");
        purchases=addTab(false,"Zakupy");
        if(tasks.getRowCount()==0)tabs.setSelectedIndex(1);
        box.add(tabs,BorderLayout.CENTER);
        JPanel bottom=new JPanel(new BorderLayout());
        bottom.add(summary,BorderLayout.NORTH);
        JPanel buttons=new JPanel(new FlowLayout(FlowLayout.RIGHT,6,0));
        JButton cancel=new JButton("Anuluj"),edit=new JButton("Edytuj pozycję"),
            save=new JButton("Dodaj do projektu");
        cancel.addActionListener(e->dialog.dispose());
        edit.addActionListener(e->editSelected());
        save.addActionListener(e->{
            try {
                flushEditors();
                commit.accept(ProjectPlanImport.checkedSelection(rows));
                dialog.dispose();
            }catch(RuntimeException invalid) {message(invalid.getMessage());}
        });
        buttons.add(cancel);buttons.add(edit);buttons.add(save);
        bottom.add(buttons,BorderLayout.SOUTH);
        box.add(bottom,BorderLayout.SOUTH);
        updateSummary();
        dialog.add(box);
        dialog.setMinimumSize(new Dimension(560,370));
        dialog.pack();
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
    }

    private JTable addTab(boolean task,String title) {
        var model=new PlanTable(rows.stream().filter(r->r.task==task).collect(Collectors.toList()));
        JTable table=new JTable(model);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getColumnModel().getColumn(0).setMaxWidth(62);
        table.getColumnModel().getColumn(1).setPreferredWidth(185);
        table.getColumnModel().getColumn(2).setPreferredWidth(235);
        table.getColumnModel().getColumn(3).setPreferredWidth(190);
        table.setPreferredScrollableViewportSize(new Dimension(680,290));
        tabs.addTab(title+" ("+model.getRowCount()+")",new JScrollPane(table));
        return table;
    }

    private void flushEditors() {
        for(JTable table:new JTable[]{tasks,purchases}) {
            TableCellEditor editor=table.getCellEditor();
            if(editor!=null)editor.stopCellEditing();
        }
    }

    private void editSelected() {
        flushEditors();
        JTable table=tabs.getSelectedIndex()==0?tasks:purchases;
        int view=table.getSelectedRow();
        if(view<0) {message("Najpierw wybierz pozycję w tabeli.");return;}
        var row=((PlanTable)table.getModel()).entries.get(table.convertRowIndexToModel(view));
        String[] names={"","Nazwa","Termin (RRRR-MM-DD)","Czas w minutach",
            "Ilość","Jednostka","Cena za jednostkę (zł)","Notatka"};
        int[] columns=row.task?new int[]{1,2,3}:new int[]{1,4,5,6,7};
        JPanel form=new JPanel(new GridLayout(0,2,6,6));
        JTextField[] values=new JTextField[columns.length];
        for(int i=0;i<columns.length;i++) {
            form.add(new JLabel(names[columns[i]]));
            values[i]=new JTextField(row.value(columns[i]),24);
            form.add(values[i]);
        }
        JPanel content=new JPanel(new BorderLayout(0,8));
        content.add(new JLabel(row.task?"Pola zakupu z tego wiersza zostaną pominięte."
            :"Pusta cena: do ustalenia. Pola czynności zostaną pominięte."),BorderLayout.NORTH);
        content.add(form,BorderLayout.CENTER);
        while(JOptionPane.showConfirmDialog(dialog,content,"Wiersz "+row.line,
                JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)==JOptionPane.OK_OPTION) {
            String[] before=row.fields.clone();
            Arrays.fill(row.fields,1,row.fields.length,"");
            for(int i=0;i<columns.length;i++)row.fields[columns[i]]=values[i].getText();
            String error=row.error();
            if(error==null) {
                ProjectPlanImport.flagDuplicates(rows,taskKeys,costKeys,true);
                ((PlanTable)tasks.getModel()).fireTableDataChanged();
                ((PlanTable)purchases.getModel()).fireTableDataChanged();
                updateSummary();return;
            }
            System.arraycopy(before,0,row.fields,0,before.length);
            message(error);
        }
    }

    private void updateSummary() {
        int taskCount=0,costCount=0,unknown=0;
        long cost=0L;
        for(var row:rows) {
            if(!row.selected)continue;
            if(row.task)taskCount++;
            else {
                costCount++;
                if(row.error()==null&&row.hasPrice())cost+=row.amount();
                if(!row.hasPrice())unknown++;
            }
        }
        summary.setText("Wybrane: "+taskCount+" czynności / "+costCount+" zakupów · podane ceny: "
            +money.apply(cost)+(unknown>0?" · bez ceny: "+unknown:""));
    }

    private void message(String text) {
        JOptionPane.showMessageDialog(dialog,text==null?"Nie zapisano importu.":text);
    }

    private final class PlanTable extends AbstractTableModel {
        private final List<ProjectPlanImport.Row> entries;
        PlanTable(List<ProjectPlanImport.Row> entries) {this.entries=entries;}
        @Override public int getRowCount(){return entries.size();}
        @Override public int getColumnCount(){return 4;}
        @Override public String getColumnName(int col) {
            return new String[]{"Dodaj","Nazwa","Termin / koszt","Uwagi"}[col];
        }
        @Override public Class<?> getColumnClass(int col){return col==0?Boolean.class:String.class;}
        @Override public boolean isCellEditable(int row,int col){return col==0;}
        @Override public void setValueAt(Object value,int index,int col) {
            if(col==0) {entries.get(index).selected=Boolean.TRUE.equals(value);updateSummary();}
        }
        @Override public Object getValueAt(int index,int col) {
            var row=entries.get(index);
            if(col==0)return row.selected;
            if(col==1)return row.name();
            String error=row.error();
            if(col==2) {
                if(error!=null)return "Wiersz "+row.line;
                if(row.task)return row.minutes()+" min"+(row.date().isEmpty()?" · bez terminu":" · "+row.date());
                String qty=java.math.BigDecimal.valueOf(row.quantity(),3).stripTrailingZeros()
                    .toPlainString().replace('.',',');
                return qty+" "+row.unit()+" · "+(row.hasPrice()
                    ?money.apply(row.price())+" / "+row.unit()+" = "+money.apply(row.amount())
                    :"Cena do ustalenia");
            }
            return error!=null?error:row.duplicate?"Możliwy duplikat":"";
        }
    }
}
