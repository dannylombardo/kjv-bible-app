package android.database;

import java.io.Closeable;

/** Desktop stand-in for Android's Cursor. Java on purpose, so getString returns a platform type like on Android. */
public interface Cursor extends Closeable {
    int getCount();
    int getPosition();
    boolean moveToNext();
    boolean moveToFirst();
    boolean moveToPosition(int position);
    int getColumnCount();
    int getColumnIndex(String name);
    int getColumnIndexOrThrow(String name);
    String getColumnName(int index);
    boolean isNull(int index);
    int getInt(int index);
    long getLong(int index);
    short getShort(int index);
    float getFloat(int index);
    double getDouble(int index);
    String getString(int index);
    byte[] getBlob(int index);
    @Override void close();
}
