package local.delta.collector;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;

public final class UpdateProvider extends ContentProvider {
    static final Uri URI=Uri.parse("content://local.delta.collector.update/update.apk");
    static final Uri MANAGER=URI.buildUpon().path("/shizuku.apk").build();
    static File manager(Context context){return new File(context.getCacheDir(),"verified-shizuku.apk");}
    private File file(Uri uri){return MANAGER.equals(uri)?manager(getContext()):apk(getContext());}
    static final String TYPE="application/vnd.android.package-archive";
    static File apk(Context context){return new File(context.getCacheDir(),"verified-update.apk");}
    public boolean onCreate(){return true;}
    public String getType(Uri uri){return URI.equals(uri) || MANAGER.equals(uri)?TYPE:null;}
    public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        if(getType(uri)==null || !"r".equals(mode))throw new FileNotFoundException();
        return ParcelFileDescriptor.open(file(uri),ParcelFileDescriptor.MODE_READ_ONLY);
    }
    public Cursor query(Uri uri,String[] projection,String selection,String[] args,String sort){
        if(getType(uri)==null)return null;
        if(projection==null)projection=new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE};
        MatrixCursor cursor=new MatrixCursor(projection);
        MatrixCursor.RowBuilder row=cursor.newRow();
        for(String column:projection){
            if(OpenableColumns.DISPLAY_NAME.equals(column))row.add(uri.getLastPathSegment());
            else if(OpenableColumns.SIZE.equals(column))row.add(file(uri).length());
            else row.add(null);
        }
        return cursor;
    }
    public Uri insert(Uri uri,ContentValues values){throw new UnsupportedOperationException();}
    public int delete(Uri uri,String s,String[] args){throw new UnsupportedOperationException();}
    public int update(Uri uri,ContentValues values,String s,String[] args){throw new UnsupportedOperationException();}
}
