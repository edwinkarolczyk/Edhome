package com.edwinkarolczyk.edhome;

import android.content.ContentResolver;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.AtomicFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Local, bounded display JPEGs. Backups and LAN keep the existing thumbnails. */
final class ProjectTaskPhotoPreview {
    private static final int MAX_EDGE = 1600;
    private static final int MAX_SOURCE_EDGE = 20000;
    private static final Pattern NAME = Pattern.compile("([1-9][0-9]*)-([12])-([0-9a-f]{64})[.]jpg");
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private ProjectTaskPhotoPreview() { }

    private static File folder(Context context) {
        return new File(context.getFilesDir(), "project-task-previews");
    }

    private static String key(long taskId,int slot,String thumbnail) {
        byte[] bytes;
        try {
            bytes = MessageDigest.getInstance("SHA-256")
                .digest(thumbnail.getBytes(StandardCharsets.US_ASCII));
        } catch(NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
        StringBuilder name = new StringBuilder().append(taskId).append('-').append(slot).append('-');
        for(byte b:bytes)name.append(HEX[(b&255)>>>4]).append(HEX[b&15]);
        return name.append(".jpg").toString();
    }

    static Bitmap prepare(ContentResolver resolver,Uri source) throws Exception {
        BitmapFactory.Options bounds=new BitmapFactory.Options();
        bounds.inJustDecodeBounds=true;
        try(InputStream input=resolver.openInputStream(source)) {
            if(input==null)throw new IllegalArgumentException("Nie można odczytać zdjęcia.");
            BitmapFactory.decodeStream(input,null,bounds);
        }
        int edge=Math.max(bounds.outWidth,bounds.outHeight);
        if(bounds.outWidth<=0||bounds.outHeight<=0||edge>MAX_SOURCE_EDGE)
            throw new IllegalArgumentException("Nieobsługiwany format zdjęcia.");
        BitmapFactory.Options options=new BitmapFactory.Options();
        options.inSampleSize=1;
        while(edge/options.inSampleSize>MAX_EDGE*2)options.inSampleSize*=2;
        Bitmap image;
        try(InputStream input=resolver.openInputStream(source)) {
            if(input==null)throw new IllegalArgumentException("Nie można odczytać zdjęcia.");
            image=BitmapFactory.decodeStream(input,null,options);
        }
        if(image==null)throw new IllegalArgumentException("Nie rozpoznano zdjęcia.");
        try {
            return fit(image);
        } catch(RuntimeException|OutOfMemoryError error) {
            image.recycle();
            throw error;
        }
    }

    private static Bitmap fit(Bitmap image) {
        int w=image.getWidth(),h=image.getHeight();
        float scale=MAX_EDGE/(float)Math.max(w,h);
        if(scale>=1f)return image;
        Bitmap resized=Bitmap.createScaledBitmap(image,Math.max(1,Math.round(w*scale)),
            Math.max(1,Math.round(h*scale)),true);
        if(resized!=image)image.recycle();
        return resized;
    }

    static void save(Context context,long taskId,int slot,String thumbnail,Bitmap image)
            throws Exception {
        File dir=folder(context);
        if(!dir.isDirectory()&&!dir.mkdirs()&&!dir.isDirectory())
            throw new IllegalStateException("Nie utworzono katalogu zdjęć czynności.");
        AtomicFile file=new AtomicFile(new File(dir,key(taskId,slot,thumbnail)));
        FileOutputStream output=file.startWrite();
        try {
            if(!image.compress(Bitmap.CompressFormat.JPEG,90,output))
                throw new IllegalStateException("Nie udało się zapisać podglądu zdjęcia.");
            file.finishWrite(output);
        } catch(Exception error) {
            file.failWrite(output);
            throw error;
        }
    }

    static Bitmap load(Context context,long taskId,int slot,String thumbnail) {
        if(thumbnail==null||thumbnail.isEmpty())return null;
        File base=new File(folder(context),key(taskId,slot,thumbnail));
        if(!base.isFile()&&!new File(base.getPath()+".bak").isFile())return null;
        BitmapFactory.Options options=new BitmapFactory.Options();
        options.inPreferredConfig=Bitmap.Config.RGB_565;
        try(InputStream input=new AtomicFile(base).openRead()) {
            return BitmapFactory.decodeStream(input,null,options);
        } catch(Exception|OutOfMemoryError unavailable) {
            return null;
        }
    }

    static void remove(Context context,long taskId,int slot,String thumbnail) {
        if(thumbnail!=null&&!thumbnail.isEmpty())
            new AtomicFile(new File(folder(context),key(taskId,slot,thumbnail))).delete();
    }

    /** Discard stale private previews after task deletion, replacement or restore. */
    static void prune(Context context,SQLiteDatabase db) {
        File[] files=folder(context).listFiles();
        if(files==null)return;
        for(File path:files) {
            String name=path.getName();
            String base=name.endsWith(".bak")||name.endsWith(".new")
                ?name.substring(0,name.length()-4):name;
            Matcher match=NAME.matcher(base);
            if(!match.matches())continue;
            try {
                long taskId=Long.parseLong(match.group(1));
                int slot=Integer.parseInt(match.group(2));
                String thumbnail=ProjectStore.taskThumbnail(db,taskId,slot);
                if(thumbnail==null||thumbnail.isEmpty()||!key(taskId,slot,thumbnail).equals(base))
                    new AtomicFile(new File(path.getParentFile(),base)).delete();
            } catch(NumberFormatException ignored) { }
        }
    }
}
