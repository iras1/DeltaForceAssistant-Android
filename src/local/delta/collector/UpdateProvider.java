package local.delta.collector;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;

public final class UpdateProvider extends ContentProvider {
    static final Uri URI=Uri.parse("content://local.delta.collector.update/update.apk");
    static final String TYPE="application/vnd.android.package-archive";
    static File apk(Context context){return new File(context.getCacheDir(),"verified-update.apk");}
    public boolean onCreate(){return true;}
    public String getType(Uri uri){return URI.equals(uri)?TYPE:null;}
    public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        if(!URI.equals(uri) || !"r".equals(mode))throw new FileNotFoundException();
        return ParcelFileDescriptor.open(apk(getContext()),ParcelFileDescriptor.MODE_READ_ONLY);
    }
    public Cursor query(Uri uri,String[] projection,String selection,String[] args,String sort){
        if(!URI.equals(uri))return null;
        if(projection==null)projection=new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE};
        MatrixCursor cursor=new MatrixCursor(projection);
        MatrixCursor.RowBuilder row=cursor.newRow();
        for(String column:projection){
            if(OpenableColumns.DISPLAY_NAME.equals(column))row.add("update.apk");
            else if(OpenableColumns.SIZE.equals(column))row.add(apk(getContext()).length());
            else row.add(null);
        }
        return cursor;
    }
    public Uri insert(Uri uri,ContentValues values){throw new UnsupportedOperationException();}
    public int delete(Uri uri,String s,String[] args){throw new UnsupportedOperationException();}
    public int update(Uri uri,ContentValues values,String s,String[] args){throw new UnsupportedOperationException();}
}
