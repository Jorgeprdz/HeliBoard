// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings;
import android.app.Activity;
import android.os.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.provider.Settings;
import android.widget.*;
import android.util.Base64;
import androidx.core.content.FileProvider;
import java.io.*;
import java.net.*;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.util.UUID;
import java.util.concurrent.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

public final class UpdateActivity extends Activity {
    // Disabled until a release origin and a separate public manifest key are provisioned.
    private static final String ORIGIN = "", PUBLIC_KEY = "";
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile int generation;
    private volatile HttpsURLConnection active;
    private TextView status;
    private Button check, download, cancel;
    private LinearLayout layout;
    private PackageInfo installed;
    private UpdatePolicy offer;
    private long version(PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }
    private Button button(String text, Runnable action) {
        Button b = new Button(this);
        b.setText(text);
        b.setOnClickListener(v -> action.run());
        layout.addView(b);
        return b;
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        try { installed=getPackageManager().getPackageInfo(getPackageName(),PackageManager.GET_SIGNATURES); }
        catch(PackageManager.NameNotFoundException e){finish();return;}
        ScrollView scroll = new ScrollView(this);
        layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(20*getResources().getDisplayMetrics().density);
        layout.setPadding(pad,pad,pad,pad);
        scroll.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),
                    i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;
        });
        scroll.addView(layout);
        setContentView(scroll);
        button("Volver",this::finish);
        TextView title=new TextView(this);
        title.setText("Tactic Keyboard · "+installed.versionName);
        title.setTextSize(21);
        layout.addView(title);
        status=new TextView(this);
        status.setTextSize(17);
        status.setAccessibilityLiveRegion(TextView.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setPadding(0,pad,0,pad);
        layout.addView(status);
        CheckBox auto=new CheckBox(this);
        auto.setText("Comprobar al abrir esta sección");
        SharedPreferences prefs=getPreferences(MODE_PRIVATE);
        auto.setChecked(prefs.getBoolean("check",false));
        auto.setOnCheckedChangeListener((b,on)->prefs.edit().putBoolean("check",on).apply());
        layout.addView(auto);
        check=button("Comprobar de nuevo",()->start(false));
        download=button("Descargar e instalar",()->start(true));
        cancel=button("Cancelar",this::stopJob);
        boolean ready=!ORIGIN.isEmpty()&&!PUBLIC_KEY.isEmpty();
        show(ready?"Comprobación manual disponible.":"Canal de actualizaciones sin configurar. No se realizó ninguna conexión.",false);
        check.setEnabled(ready);
        auto.setEnabled(ready);
        if(ready && auto.isChecked()) start(false);
    }
    private void show(String message,boolean busy){
        status.setText(message);
        cancel.setVisibility(busy?Button.VISIBLE:Button.GONE);
        check.setEnabled(!busy);
        download.setVisibility(!busy&&offer!=null?Button.VISIBLE:Button.GONE);
    }
    private void stopJob(){
        generation++;
        HttpsURLConnection c=active;
        if(c!=null)new Thread(c::disconnect, "UpdateDisconnect").start();
        if(status!=null)show("Operación cancelada.",false);
    }
    @Override protected void onDestroy(){stopJob();worker.shutdownNow();super.onDestroy();}
    private InputStream open(String url)throws IOException{
        HttpsURLConnection c=(HttpsURLConnection)new URL(url).openConnection();
        active=c;
        c.setConnectTimeout(6000);
        c.setReadTimeout(10000);
        c.setInstanceFollowRedirects(false);
        c.setUseCaches(false);
        if(c.getResponseCode()!=200)throw new IOException();
        return c.getInputStream();
    }
    private UpdatePolicy lookup()throws Exception{
        try(InputStream in=open(ORIGIN);ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
            byte[] buf=new byte[4096];
            int n;
            while((n=in.read(buf))!=-1){
                if(bytes.size()+n>32768)throw new IOException();
                bytes.write(buf,0,n);
            }
            JSONObject obj=new JSONObject(bytes.toString("UTF-8"));
            PublicKey key=KeyFactory.getInstance("RSA").generatePublic(
                    new X509EncodedKeySpec(Base64.decode(PUBLIC_KEY,Base64.DEFAULT)));
            return UpdatePolicy.verify(Base64.decode(obj.getString("payload"),Base64.DEFAULT),
                    Base64.decode(obj.getString("signature"),Base64.DEFAULT),key,getPackageName(),version(installed),ORIGIN);
        }
    }
    private void start(boolean install){
        if(install && Build.VERSION.SDK_INT>=26&&!getPackageManager().canRequestPackageInstalls()){
            show("Autoriza a Tactic como origen y vuelve a pulsar Descargar.",false);
            try{startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())));}
            catch(ActivityNotFoundException e){show("Instalación restringida por Android.",false);}
            return;
        }
        int token=++generation;
        UpdatePolicy selected=offer;
        show(install?"Descargando…":"Comprobando…",true);
        worker.execute(()->{
            File file=null;
            try{
                if(token!=generation)return;
                if(!install){
                    UpdatePolicy p=lookup();
                    runOnUiThread(()->{
                        if(token!=generation)return;
                        offer=p.version>version(installed)?p:null;
                        show(offer==null?"Versión al día.":"Versión "+p.version+" · "+p.size+" bytes\n"+p.notes,false);
                    });
                    return;
                }
                File dir=new File(getCacheDir(),"gif-share/updates");
                if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException();
                File[] previous=dir.listFiles();
                if(previous!=null)for(File old:previous){
                    if(old.getName().endsWith(".apk") && old.lastModified()<System.currentTimeMillis()-86400000L)old.delete();
                }
                file=new File(dir,UUID.randomUUID()+".apk");
                final File apk=file;
                final long[] last={-1};
                try(InputStream in=open(selected.url);OutputStream out=new FileOutputStream(apk)){
                    selected.download(in,out,dir.getUsableSpace(),version(installed),bytes->{
                        long percent=bytes*100/selected.size;
                        if(last[0]!=percent){
                            last[0]=percent;
                            runOnUiThread(()->{if(token==generation)status.setText("Descargando "+percent+" %");});
                        }
                        return generation==token;
                    });
                }
                PackageInfo next=getPackageManager().getPackageArchiveInfo(apk.getPath(),PackageManager.GET_SIGNATURES);
                if(next==null||!getPackageName().equals(next.packageName)||version(next)!=selected.version
                        || installed.signatures==null||installed.signatures.length!=1||next.signatures==null
                        || next.signatures.length!=1||!installed.signatures[0].equals(next.signatures[0]))throw new SecurityException();
                runOnUiThread(()->{
                    if(token!=generation){apk.delete();return;}
                    try{
                        Uri uri=FileProvider.getUriForFile(this,getPackageName()+".gifcontent",apk);
                        startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                        show("Confirma la instalación en Android.",false);
                    }catch(RuntimeException e){apk.delete();show("No se pudo abrir el instalador.",false);}
                });
            }catch(Exception e){
                if(file!=null)file.delete();
                runOnUiThread(()->{if(token==generation)show(e instanceof SecurityException?
                        "Actualización rechazada por seguridad.":"No se pudo completar. Revisa la conexión y el espacio.",false);});
            }finally{if(active!=null)active.disconnect();active=null;}
        });
    }
}
