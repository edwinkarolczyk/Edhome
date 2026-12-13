package com.edhome.shared;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Local, bounded CSV import. Parsing, viewing and editing never write project data. */
public final class ProjectPlanImport {
    public static final String HEADER="typ;nazwa;termin;minuty;ilosc;jednostka;cena;notatka";
    private static final String[] COLUMNS=HEADER.split(";");
    private static final int MAX_BYTES=256*1024,MAX_ROWS=200;

    private ProjectPlanImport() {}

    public static List<Row> load(InputStream input) throws IOException {
        if(input==null)throw new IOException("Nie udało się otworzyć pliku.");
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        byte[] chunk=new byte[8192];
        int n;
        while((n=input.read(chunk))!=-1) {
            if(bytes.size()+n>MAX_BYTES)throw fail("Plik przekracza 256 KB.");
            bytes.write(chunk,0,n);
        }
        try {
            return parse(StandardCharsets.UTF_8.newDecoder()
                .decode(ByteBuffer.wrap(bytes.toByteArray())).toString());
        }catch(java.nio.charset.CharacterCodingException encoding) {
            throw fail("Zapisz plik w Excelu jako CSV UTF-8 i spróbuj ponownie.");
        }
    }

    public static List<Row> parse(String text) {
        if(text.startsWith("\ufeff"))text=text.substring(1);
        List<Row> items=new ArrayList<>();
        List<String> fields=new ArrayList<>();
        StringBuilder field=new StringBuilder();
        boolean quoted=false,closed=false,header=false;
        int line=1,start=1;
        for(int i=0;i<=text.length();i++) {
            boolean end=i==text.length();
            char c=end?'\n':text.charAt(i);
            if(c=='\r') {
                if(i+1<text.length()&&text.charAt(i+1)=='\n')i++;
                c='\n';
            }
            if(quoted) {
                if(end)throw fail("Niedomknięty cudzysłów w wierszu "+start+".");
                if(c=='"') {
                    if(i+1<text.length()&&text.charAt(i+1)=='"') {field.append('"');i++;}
                    else {quoted=false;closed=true;}
                } else { field.append(c); if(c=='\n')line++; }
            } else if(c==';'||c=='\n') {
                fields.add(field.toString().trim());
                field.setLength(0);closed=false;
                if(c=='\n') {
                    if(fields.stream().anyMatch(x->!x.isEmpty())) {
                        if(!header) {
                            if(fields.size()!=COLUMNS.length)throw fail("Nagłówek CSV: "+HEADER);
                            for(int j=0;j<COLUMNS.length;j++)
                                if(!COLUMNS[j].equals(key(fields.get(j))))
                                    throw fail("Nagłówek CSV: "+HEADER);
                            header=true;
                        } else {
                            if(fields.size()!=COLUMNS.length)
                                throw fail("Wiersz "+start+" musi mieć 8 kolumn, także gdy część jest pusta.");
                            if(items.size()>=MAX_ROWS)throw fail("Maksymalnie 200 pozycji w jednym pliku.");
                            items.add(new Row(start,fields.toArray(new String[0])));
                        }
                    }
                    fields.clear();
                    start=++line;
                }
            } else if(c=='"'&&field.length()==0&&!closed)quoted=true;
            else if(closed||c=='"')throw fail("Nieprawidłowy cudzysłów w wierszu "+start+".");
            else field.append(c);
            if(field.length()>2000||fields.size()>8)
                throw fail("Zbyt długie pole lub za dużo kolumn w wierszu "+start+".");
        }
        if(items.isEmpty())throw fail("CSV nie zawiera pozycji. Nagłówek: "+HEADER);
        return items;
    }

    public static final class Row {
        public final int line;
        public final boolean task;
        public final String[] fields;
        public boolean selected;
        public boolean duplicate;

        Row(int line,String[] fields) {
            this.line=line;
            this.fields=fields;
            String type=key(fields[0]);
            task="czynnosc".equals(type);
            if(!task&&!"zakup".equals(type))
                throw fail("Wiersz "+line+": typ powinien być „czynność” albo „zakup”.");
            selected=error()==null;
        }

        public String value(int column) {return fields[column].trim();}
        public String name() {return upperFirst(value(1));}
        public String date() {return value(2);}
        public int minutes() {return value(3).isEmpty()?20:Integer.parseInt(value(3));}
        public long quantity() {return value(4).isEmpty()?1000L:fixed(value(4),3);}
        public String unit() {return value(5).isEmpty()?"szt.":value(5);}
        public boolean hasPrice() {return !value(6).isEmpty();}
        public long price() {return hasPrice()?fixed(value(6),2):0L;}
        public String note() {
            return hasPrice()?value(7):"Cena do ustalenia"+(value(7).isEmpty()?"":" • "+value(7));
        }
        public long amount() {
            return BigDecimal.valueOf(quantity()).multiply(BigDecimal.valueOf(price()))
                .divide(BigDecimal.valueOf(1000),0,RoundingMode.HALF_UP).longValueExact();
        }

        public String error() {
            if(name().isEmpty()||name().length()>160||hasControl(name()))
                return "Podaj nazwę, maksymalnie 160 znaków.";
            if(task) {
                if(!Arrays.asList(fields).subList(4,8).stream().allMatch(x->x.trim().isEmpty()))
                    return "Ilość, jednostka, cena i notatka są polami zakupu.";
                if(!date().isEmpty())try {
                    if(!date().matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")||LocalDate.parse(date()).getYear()<1)
                        return "Termin podaj jako RRRR-MM-DD.";
                }catch(RuntimeException invalid) {return "Termin podaj jako RRRR-MM-DD.";}
                try {if(minutes()<20||minutes()>600)return "Podaj czas od 20 do 600 minut.";}
                catch(RuntimeException invalid) {return "Podaj czas od 20 do 600 minut.";}
            } else {
                if(!date().isEmpty()||!value(3).isEmpty())return "Termin i minuty są polami czynności.";
                try {if(quantity()<=0||quantity()>1_000_000_000L)return "Nieprawidłowa ilość.";}
                catch(RuntimeException invalid) {return "Podaj ilość, np. 1,25 (do 3 miejsc po przecinku).";}
                if(unit().length()>24||hasControl(unit()))
                    return "Jednostka może mieć do 24 znaków.";
                try {if(price()<0||price()>100_000_000_000L)return "Nieprawidłowa cena.";}
                catch(RuntimeException invalid) {return "Podaj cenę, np. 12,50 (do 2 miejsc po przecinku).";}
                try {if(amount()>100_000_000_000L)return "Wartość pozycji przekracza limit importu.";}
                catch(ArithmeticException invalid) {return "Wartość pozycji przekracza limit importu.";}
                if(value(7).length()>500)return "Notatka może mieć do 500 znaków.";
            }
            return null;
        }
    }

    public static String upperFirst(String s) {
        if(s.isEmpty())return s;
        int n=Character.charCount(s.codePointAt(0));
        return s.substring(0,n).toUpperCase(Locale.ROOT)+s.substring(n);
    }

    public static String key(String s) {
        return Normalizer.normalize(s.toLowerCase(Locale.ROOT).replace('ł','l'),Normalizer.Form.NFD)
            .replaceAll("\\p{M}+", "").trim().replaceAll("\\s+", " ");
    }

    private static boolean hasControl(String text) {
        for(int i=0;i<text.length();i++)if(Character.isISOControl(text.charAt(i)))return true;
        return false;
    }

    private static long fixed(String s,int scale) {
        if(!s.matches("[0-9]+([.,][0-9]{1,"+scale+"})?"))throw fail("Nieprawidłowa liczba.");
        return new BigDecimal(s.replace(',','.')).movePointRight(scale).longValueExact();
    }

    public static void flagDuplicates(List<Row> rows,Set<String> taskKeys,Set<String> costKeys,
            boolean unselectNewDuplicates) {
        Set<String> tasks=new HashSet<>(taskKeys),costs=new HashSet<>(costKeys);
        for(Row row:rows) {
            String name=key(row.name());
            boolean duplicate=!name.isEmpty()&&!(row.task?tasks:costs).add(name);
            if(unselectNewDuplicates&&duplicate&&!row.duplicate)row.selected=false;
            row.duplicate=duplicate;
        }
    }

    public static List<Row> checkedSelection(List<Row> rows) {
        List<Row> selected=new ArrayList<>();
        for(Row row:rows) {
            if(!row.selected)continue;
            String error=row.error();
            if(error!=null)throw fail("Wiersz "+row.line+": "+error);
            selected.add(row);
        }
        if(selected.isEmpty())throw fail("Zaznacz przynajmniej jedną poprawną pozycję.");
        return selected;
    }

    private static IllegalArgumentException fail(String message) {
        return new IllegalArgumentException(message);
    }
}
