package com.example.clocarmus.library;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.IOException;

/** Test APK only. Java keeps the separate provider process independent of the target APK's Kotlin runtime. */
public final class TagLibTestDocumentsProvider extends ContentProvider {
    public static final String AUTHORITY = "com.smishberma.clocarmus.test.taglib.documents";
    public static final String ROOT = "opaque-root";
    private static final String[] COLUMNS = {
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_SIZE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED
    };

    @Override public boolean onCreate() { return true; }

    private File file(String id) throws IOException {
        String asset;
        switch (id) {
            case "opaque-mp3": asset = "taglib-prototype.mp3"; break;
            case "opaque-flac": asset = "taglib-prototype.flac"; break;
            case "opaque-m4a": asset = "native-aac.m4a"; break;
            case "opaque-opus": asset = "native-opus.opus"; break;
            case "opaque-aac": asset = "native-adts.aac"; break;
            case "opaque-amr": asset = "native-fallback.amr"; break;
            default: throw new IllegalArgumentException(id);
        }
        File directory = new File(getContext().getCacheDir(), "taglib-provider");
        directory.mkdirs();
        File file = new File(directory, asset);
        if (!file.exists()) {
            try (InputStream input = getContext().getAssets().open(file.getName());
                 FileOutputStream output = new FileOutputStream(file)) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            }
        }
        return file;
    }

    private void document(MatrixCursor cursor, String id) throws IOException {
        File file = id.equals(ROOT) ? null : file(id);
        MatrixCursor.RowBuilder row = cursor.newRow();
        for (String column : cursor.getColumnNames()) {
            Object value = null;
            if (column.equals(DocumentsContract.Document.COLUMN_DOCUMENT_ID)) value = id;
            else if (column.equals(DocumentsContract.Document.COLUMN_DISPLAY_NAME)) value = file == null ? "Test root" : file.getName();
            else if (column.equals(DocumentsContract.Document.COLUMN_MIME_TYPE)) value = file == null ? DocumentsContract.Document.MIME_TYPE_DIR : "audio/" + file.getName().substring(file.getName().lastIndexOf('.') + 1);
            else if (column.equals(DocumentsContract.Document.COLUMN_SIZE)) value = file == null ? 0L : file.length();
            else if (column.equals(DocumentsContract.Document.COLUMN_LAST_MODIFIED)) value = file == null ? 1L : file.lastModified();
            row.add(column, value);
        }
    }

    @Override public MatrixCursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        MatrixCursor cursor = new MatrixCursor(projection == null ? COLUMNS : projection);
        try {
            String id = DocumentsContract.getDocumentId(uri);
            if ("children".equals(uri.getLastPathSegment())) {
                if (!id.equals(ROOT)) throw new IllegalArgumentException(id);
                document(cursor, "opaque-mp3");
                document(cursor, "opaque-flac");
                document(cursor, "opaque-m4a");
                document(cursor, "opaque-opus");
                document(cursor, "opaque-aac");
            } else document(cursor, id);
            return cursor;
        } catch (IOException error) {
            cursor.close();
            throw new IllegalStateException(error);
        }
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws java.io.FileNotFoundException {
        if (!mode.equals("r")) throw new SecurityException("Read only");
        try {
            return ParcelFileDescriptor.open(file(DocumentsContract.getDocumentId(uri)), ParcelFileDescriptor.MODE_READ_ONLY);
        } catch (IOException error) { throw new java.io.FileNotFoundException(error.toString()); }
    }
    @Override public String getType(Uri uri) { return "audio/*"; }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
}
