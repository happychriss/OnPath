package com.onpath.app.e2e;

/** Helper branch only: a mail app in its own process (Java: the test APK has no Kotlin library of its own). */
public class FakeMail extends android.app.Activity {
    @Override protected void onCreate(android.os.Bundle b) {
        super.onCreate(b);
        android.content.Intent i = getIntent();
        String r;
        try {
            android.net.Uri u = i.getParcelableExtra(android.content.Intent.EXTRA_STREAM);
            java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(getContentResolver().openInputStream(u));
            StringBuilder n = new StringBuilder();
            for (java.util.zip.ZipEntry e; (e = z.getNextEntry()) != null; ) n.append(e.getName()).append(' ');
            r = i.getAction() + " to " + java.util.Arrays.toString(i.getStringArrayExtra(android.content.Intent.EXTRA_EMAIL))
                + " subject " + i.getStringExtra(android.content.Intent.EXTRA_SUBJECT) + " text " + i.getStringExtra(android.content.Intent.EXTRA_TEXT) + " zip " + n;
        } catch (Exception e) { r = "FAILED " + e; }
        android.util.Log.i("OnPathProbe", "mail app got: " + r.replace('\n', '|'));
        android.widget.TextView t = new android.widget.TextView(this); t.setPadding(40, 200, 40, 40); t.setText("Mail app got: " + r); setContentView(t);
    }
}
