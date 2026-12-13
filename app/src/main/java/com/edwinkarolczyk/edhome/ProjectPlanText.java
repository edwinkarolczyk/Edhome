package com.edwinkarolczyk.edhome;

import com.edhome.shared.ProjectPlanImport;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Text/file sources converge on one import format and one bounded preview parser. */
final class ProjectPlanText {
    private static final int LIMIT=256*1024;
    static final String EXAMPLE=ProjectPlanImport.HEADER+"\n"
        +"czynność;Zmierzyć pomieszczenie;;30;;;;\n"
        +"zakup;Taśma malarska;;;2;szt.;7,50;Przykład ceny za sztukę\n";

    private ProjectPlanText() {}

    static boolean tooLong(CharSequence text) {
        if(text==null)return false;
        if(text.length()>LIMIT)return true;
        return text.toString().getBytes(StandardCharsets.UTF_8).length>LIMIT;
    }

    static List<ProjectPlanImport.Row> pasted(String raw) {
        if(tooLong(raw))throw new IllegalArgumentException("Tekst przekracza 256 KB. Podziel plan na mniejsze części.");
        if(raw==null||raw.trim().isEmpty())
            throw new IllegalArgumentException("Wklej tekst CSV z nagłówkiem.");
        String text=raw.trim();
        int newline=text.indexOf('\n');
        if(text.startsWith("```")&&newline>=0&&text.endsWith("```")) {
            String fence=text.substring(3,newline).trim();
            if(fence.isEmpty()||"csv".equalsIgnoreCase(fence))
                text=text.substring(newline+1,text.length()-3).trim();
        }
        return ProjectPlanImport.parse(text);
    }

    static List<ProjectPlanImport.Row> file(InputStream source) throws IOException {
        if(source==null)throw new IOException("Nie udało się otworzyć pliku.");
        BufferedInputStream input=new BufferedInputStream(source);
        input.mark(8);
        int a=input.read(),b=input.read(),c=input.read(),d=input.read();
        input.reset();
        if((a=='P'&&b=='K'&&c==3&&d==4)||(a==0xd0&&b==0xcf&&c==0x11&&d==0xe0))
            throw new IllegalArgumentException("To nie jest CSV. Zapisz arkusz jako CSV UTF-8 albo wklej tekst planu.");
        if((a==0xff&&b==0xd8)||(a==0x89&&b=='P'&&c=='N'&&d=='G')
                ||(a=='%'&&b=='P'&&c=='D'&&d=='F')||(a=='G'&&b=='I'&&c=='F'))
            throw new IllegalArgumentException("Wybrano zdjęcie lub PDF. Wybierz plik CSV albo wklej tekst planu.");
        return ProjectPlanImport.load(input);
    }
}
