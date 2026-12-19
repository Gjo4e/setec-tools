package mk.seteczaliha.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.vision.barcode.BarcodeScanner;
import com.google.mlkit.vision.barcode.BarcodeScanning;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.barcode.BarcodeScannerOptions;
import com.google.mlkit.vision.common.InputImage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Dedicated Data Matrix camera scanner. Existing OCR SKU scanner remains unchanged. */
public final class DataMatrixScannerActivity extends ComponentActivity {
    private final ExecutorService executor=Executors.newSingleThreadExecutor();
    private final AtomicBoolean busy=new AtomicBoolean(false);
    private final BarcodeScanner scanner=BarcodeScanning.getClient(
        new BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_DATA_MATRIX, Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E, Barcode.FORMAT_CODE_128, Barcode.FORMAT_CODE_39, Barcode.FORMAT_ITF).build());
    private boolean smart;
    private String previousText="";
    private String pendingBarcode="";
    private int barcodeFrames=0;
    private final com.google.mlkit.vision.text.TextRecognizer ocr=com.google.mlkit.vision.text.TextRecognition.getClient(com.google.mlkit.vision.text.latin.TextRecognizerOptions.DEFAULT_OPTIONS);
    private ProcessCameraProvider provider;
    private PreviewView preview;
    private TextView status;
    private android.view.View guide;
    private TextView hint;
    private Button trigger, autoToggle, shapeToggle;
    private volatile boolean automatic=true;
    private volatile boolean lineMode=false;
    private volatile boolean captureRequested=false;
    private String lastPayload="";
    private boolean finished=false;
    private ActivityResultLauncher<String> permission;

    @Override public void onCreate(Bundle state) {
        Aurora.prepare(this);
        super.onCreate(state);smart=getIntent().getBooleanExtra("smart_scan",false);
        getWindow().setStatusBarColor(Color.BLACK);
        // In the List tab scanning must start only after the user taps Scan.
        automatic=!getIntent().getBooleanExtra("batch_manual_default",false);
        permission=registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
            if(granted) startCamera();
            else status.setText("Потребна е дозвола за камера. Можеш рачно да внесеш шифра.");
        });
        FrameLayout root=new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        setContentView(root);
        preview=new PreviewView(this);
        preview.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        root.addView(preview,new FrameLayout.LayoutParams(-1,-1));
        guide=new android.view.View(this);
        GradientDrawable border=new GradientDrawable();
        border.setColor(Color.TRANSPARENT);
        border.setCornerRadius(dp(14));
        border.setStroke(dp(3),Aurora.enabled(this)?Aurora.MINT:0xFF28B4FF);
        guide.setBackground(border);
        FrameLayout.LayoutParams gp=new FrameLayout.LayoutParams(dp(230),dp(230),Gravity.CENTER);
        root.addView(guide,gp);
        hint=new TextView(this);
        hint.setText("Скенирај баркод · EAN / UPC / Data Matrix");
        hint.setTextColor(Color.WHITE);hint.setTextSize(18);
        hint.setGravity(Gravity.CENTER);hint.setPadding(dp(20),dp(20),dp(20),dp(20));
        hint.setBackgroundColor(Aurora.enabled(this)?Aurora.BLACK:0xDD0B1C2E);
        root.addView(hint,new FrameLayout.LayoutParams(-1,-2,Gravity.TOP));
        LinearLayout bottom=new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setPadding(dp(16),dp(14),dp(16),dp(18));
        bottom.setBackgroundColor(Aurora.enabled(this)?Aurora.BLACK:0xF00B1C2E);
        root.addView(bottom,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
        status=new TextView(this);
        status.setText("Барам баркод…");
        status.setTextColor(Color.WHITE);status.setTextSize(16);status.setGravity(Gravity.CENTER);
        bottom.addView(status);
        LinearLayout controls=new LinearLayout(this);
        controls.setGravity(Gravity.CENTER);
        bottom.addView(controls);
        autoToggle=button("Автоматски: "+(automatic?"ON":"OFF"),0xFF176A9C);
        shapeToggle=button("Рамка: квадрат",0xFF176A9C);
        controls.addView(autoToggle,new LinearLayout.LayoutParams(0,dp(48),1));
        controls.addView(shapeToggle,new LinearLayout.LayoutParams(0,dp(48),1));
        trigger=button("СКЕНИРАЈ СЕГА",0xFF258BFF);
        bottom.addView(trigger,new LinearLayout.LayoutParams(-1,dp(52)));
        trigger.setVisibility(android.view.View.GONE);
        autoToggle.setOnClickListener(v->{automatic=!automatic;captureRequested=false;updateMode();});
        shapeToggle.setOnClickListener(v->{lineMode=!lineMode;captureRequested=false;updateMode();});
        trigger.setOnClickListener(v->{captureRequested=true;status.setText("Читам само во означената зона…");});
        updateMode();
        LinearLayout actions=new LinearLayout(this);
        bottom.addView(actions);
        Button back=button("Назад",0xFF173B60),manual=button("Внеси шифра",0xFF258BFF);
        actions.addView(back,new LinearLayout.LayoutParams(0,dp(52),1));
        actions.addView(manual,new LinearLayout.LayoutParams(0,dp(52),1));
        back.setOnClickListener(v->finish());
        manual.setOnClickListener(v->confirmPayload(lastPayload));
        if(ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)
            startCamera();
        else permission.launch(Manifest.permission.CAMERA);
    }
    private Button button(String label,int color) {
        Button b=new Button(this);b.setText(label);b.setAllCaps(false);
        b.setTextColor(Color.WHITE);b.setBackgroundTintList(ColorStateList.valueOf(color)); Aurora.button(b,color);return b;
    }
    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> future=ProcessCameraProvider.getInstance(this);
        future.addListener(()->{
            if(finished||isFinishing())return;
            try {
                provider=future.get();
                Preview p=new Preview.Builder().build();
                p.setSurfaceProvider(preview.getSurfaceProvider());
                ImageAnalysis analysis=new ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build();
                analysis.setAnalyzer(executor,proxy->{
                    if(finished||!busy.compareAndSet(false,true)){proxy.close();return;}
                    if(!automatic&&!captureRequested){busy.set(false);proxy.close();return;}
                    Bitmap original=proxy.toBitmap();
                    Matrix rotation=new Matrix();
                    rotation.postRotate(proxy.getImageInfo().getRotationDegrees());
                    Bitmap upright=Bitmap.createBitmap(original,0,0,original.getWidth(),original.getHeight(),rotation,true);
                    // Map the EXACT visible blue guide to the camera bitmap.
                    // PreviewView FILL_CENTER scales and center-crops the camera image.
                    // A percentage of the bitmap is NOT the same as the visible guide.
                    int w=upright.getWidth(),h=upright.getHeight();
                    int viewW=preview.getWidth(),viewH=preview.getHeight();
                    int guideW=guide.getWidth(),guideH=guide.getHeight();
                    if(viewW<=0||viewH<=0||guideW<=0||guideH<=0){busy.set(false);proxy.close();return;}
                    int[] previewXY=new int[2],guideXY=new int[2];
                    preview.getLocationOnScreen(previewXY);
                    guide.getLocationOnScreen(guideXY);
                    float scale=Math.max((float)viewW/w,(float)viewH/h);
                    float offsetX=(viewW-w*scale)/2f,offsetY=(viewH-h*scale)/2f;
                    float left=guideXY[0]-previewXY[0],top=guideXY[1]-previewXY[1];
                    int x=Math.max(0,Math.min(w-1,(int)Math.ceil((left-offsetX)/scale)));
                    int y=Math.max(0,Math.min(h-1,(int)Math.ceil((top-offsetY)/scale)));
                    int right=Math.max(x+1,Math.min(w,(int)Math.floor((left+guideW-offsetX)/scale)));
                    int bottom=Math.max(y+1,Math.min(h,(int)Math.floor((top+guideH-offsetY)/scale)));
                    Bitmap region=Bitmap.createBitmap(upright,x,y,right-x,bottom-y);
                    InputImage input=InputImage.fromBitmap(region,0);
                    scanner.process(input).addOnSuccessListener(codes->{
                        if(finished)return;
                        for(Barcode code:codes) {
                            if(code.getFormat()==Barcode.FORMAT_UNKNOWN)continue;
                            String payload=code.getRawValue();
                            if(payload!=null)payload=payload.trim();
                            if(payload!=null&&!payload.trim().isEmpty()){
                                if(smart){if(payload.equals(pendingBarcode))barcodeFrames++;else{pendingBarcode=payload;barcodeFrames=1;}break;}
                                finished=true;
                                captureRequested=false;
                                lastPayload=payload;
                                if(provider!=null)provider.unbindAll();
                                completeScan(payload);
                                break;
                            }
                        }
                    }).addOnFailureListener(e->status.setText("Неуспешно читање. Приближи го кодот."))
                    .addOnCompleteListener(t->{
                        if(smart&&!finished){
                            ocr.process(InputImage.fromBitmap(upright,0)).addOnSuccessListener(result->{
                                if(finished)return;
                                java.util.List<SmartModelSelector.Line> lines=new java.util.ArrayList<>();
                                String sku="";
                                for(com.google.mlkit.vision.text.Text.TextBlock block:result.getTextBlocks())for(com.google.mlkit.vision.text.Text.Line line:block.getLines()){
                                    String value=line.getText().trim();
                                    java.util.regex.Matcher match=java.util.regex.Pattern.compile("(?i)(?:SKU|шифра|код)\\s*[:#-]?\\s*([0-9]{5})\\b").matcher(value);
                                    if(match.find())sku=match.group(1);
                                    
                                    Rect rect=line.getBoundingBox();
                                    lines.add(new SmartModelSelector.Line(value,rect==null?0:rect.top,rect==null?0:rect.height()));
                                }
                                java.util.List<ModelNameParser.Candidate> models=SmartModelSelector.rank(lines);
                                String candidate=!sku.isEmpty()?sku:models.isEmpty()?"":models.get(0).model;
                                if(sku.isEmpty()&&candidate.toLowerCase(java.util.Locale.ROOT).matches(".*(adapt.*sync|refresh|pixels|resolution|snapdragon|mediatek|helio|dimensity|ratio|[0-9]+gb|[0-9]+hz|[0-9]+mah).*"))candidate="";
                                if(!candidate.isEmpty()&&(!automatic||candidate.equals(previousText))){
                                    finished=true;
                                    Intent data=new Intent().putExtra(!sku.isEmpty()?ScannerActivity.EXTRA_SKU:ScannerActivity.EXTRA_MODEL,candidate);
                                    Aurora.dialog(this).setTitle("Потврди препознаен текст").setMessage(candidate).setNegativeButton("Повторно",(d,which)->{finished=false;previousText="";barcodeFrames=0;}).setPositiveButton("Пребарај",(d,which)->{setResult(Activity.RESULT_OK,data);finish();}).setOnCancelListener(d->{finished=false;previousText="";}).show();
                                }
                                previousText=candidate;
                                if(!finished&&candidate.isEmpty()&&(barcodeFrames>=5||!automatic)&&!pendingBarcode.isEmpty()){finished=true;completeScan(pendingBarcode);}
                                else if(!finished)status.setText(candidate.isEmpty()?"Барам шифра, модел или баркод…":"Прочитано: "+candidate);
                            }).addOnCompleteListener(done->{if(!automatic)captureRequested=false;busy.set(false);proxy.close();});
                        }else{if(!automatic)captureRequested=false;busy.set(false);proxy.close();}
                    });
                });
                provider.unbindAll();
                provider.bindToLifecycle(this,CameraSelector.DEFAULT_BACK_CAMERA,p,analysis);
            }catch(Exception e){status.setText("Камерата не е достапна. Внеси шифра рачно.");}
        },ContextCompat.getMainExecutor(this));
    }
    private void updateMode(){
        autoToggle.setText("Автоматски: "+(automatic?"ON":"OFF"));
        shapeToggle.setText(lineMode?"Рамка: линија":"Рамка: квадрат");
        trigger.setVisibility(automatic?android.view.View.GONE:android.view.View.VISIBLE);
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(lineMode?-1:dp(230),dp(lineMode?80:230),Gravity.CENTER);
        if(lineMode){lp.leftMargin=dp(20);lp.rightMargin=dp(20);}
        guide.setLayoutParams(lp);
        hint.setText(smart?"ПАМЕТНО · Насочи ја целата етикета":lineMode?"ЛИНИЈА · Постави еден баркод на средината": "КВАДРАТ · Постави еден баркод во сината рамка");
        status.setText(smart?"Барам шифра, модел или баркод…":automatic?"Автоматско читање во означената зона":"Насочи го кодот и притисни СКЕНИРАЈ СЕГА");
    }
    private void completeScan(String payload) {
        Intent data=new Intent().putExtra("data_matrix_payload",payload);
        setResult(Activity.RESULT_OK,data);
        finish();
    }
    private void confirmPayload(String payload) {
        // Data Matrix may encode an EAN, internal ID, or structured fields.
        // Never assume the entire payload is a Setec SKU.
        String suggestion=DataMatrixSkuParser.suggest(payload);
        EditText sku=new EditText(this);
        sku.setInputType(InputType.TYPE_CLASS_NUMBER);
        sku.setSingleLine(true);
        sku.setHint("Шифра/код од етикетата (пр. 74478)");
        if(suggestion!=null)sku.setText(suggestion);
        String shown=payload.isEmpty()?"Кодот не е прочитан. Внеси ја шифрата од етикетата.":
            "Прочитан Data Matrix:\n"+(payload.length()>180?payload.substring(0,180)+"…":payload)+
            "\n\nПотврди ја Setec шифрата пред пребарување.";
        Aurora.dialog(this).setTitle("Пребарај на Setec")
            .setMessage(shown).setView(sku)
            .setNegativeButton("Повторно скенирај",(d,w)->{
                finished=false;lastPayload="";
                status.setText("Барам квадратен Data Matrix код…");startCamera();
            })
            .setPositiveButton("Пребарај",(d,w)->{
                String value=sku.getText().toString().trim();
                if(value.matches("[0-9]{4,8}")) {
                    Intent data=new Intent().putExtra(ScannerActivity.EXTRA_SKU,value);
                    setResult(Activity.RESULT_OK,data);finish();
                }else{
                    status.setText("Шифрата мора да има 4–8 цифри. Избери „Внеси шифра“.");
                    finished=false;startCamera();
                }
            }).show();
    }
    private int dp(int v){return Math.round(v*getResources().getDisplayMetrics().density);}
    @Override protected void onDestroy(){
        finished=true;if(provider!=null)provider.unbindAll();
        scanner.close();ocr.close();executor.shutdown();super.onDestroy();
    }
}
