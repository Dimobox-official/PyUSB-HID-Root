package local.pyusb.transfer;

import android.app.*;
import android.content.*;
import android.content.ClipboardManager;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** No background or automatic input. A session belongs to this foreground screen alone. */
public final class HidActivity extends Activity {
    private static final int NAVY=0xff112e3c, INK=0xff143947, GREEN=0xff00684f,
        MUTED=0xff506773, MINT=0xffb7f5de, BG=0xfff1f5f5, WHITE=Color.WHITE, RED=0xffa32f2d;
    private static final int OFF=0, CHECK=1, WAIT=2, READY=3, TYPING=4, CLOSING=5;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler ui=new Handler(Looper.getMainLooper());
    private RootLink link; // worker thread only
    private volatile long generation;
    private volatile boolean held;
    private int state=OFF, cursor, speed=1;
    private KeyText plan;
    private Button paste, check, connect, press, reset, pace, py, txt;
    private CheckBox idle;
    private TextView status, badge, count, layout;
    private LinearLayout page;
    private EditText code;
    private ProgressBar progress;
    private String pending;
    private final String[] speeds={"Медленно","Обычно","Быстро"};

    private int dp(int n) { return Math.round(n*getResources().getDisplayMetrics().density); }
    private GradientDrawable shape(int color, int radius) {
        GradientDrawable d=new GradientDrawable();
        d.setCornerRadius(dp(radius)); d.setColor(color);
        return d;
    }
    private TextView text(String value, int size, int color, boolean bold) {
        TextView t=new TextView(this);
        t.setText(value); t.setTextSize(size); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    private Button button(String value,int bg,int color,View.OnClickListener tap) {
        Button b=new Button(this);
        b.setAllCaps(false); b.setText(value); b.setTextSize(15);
        b.setTypeface(Typeface.DEFAULT_BOLD); b.setTextColor(color);
        b.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x291e9783),
            shape(bg,14),null));
        b.setStateListAnimator(null);
        b.setMinWidth(0); b.setMinimumWidth(0); b.setMinHeight(dp(48));
        b.setPadding(dp(9),dp(10),dp(9),dp(10));
        b.setOnClickListener(tap);
        return b;
    }
    private void add(View v,int margin) {
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.topMargin=dp(margin); page.addView(v,lp);
    }
    private LinearLayout row(View a,View b,boolean equal) {
        LinearLayout line=new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(a,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(equal?0:-2,-2,equal?1:0);
        lp.leftMargin=dp(8); line.addView(b,lp);
        return line;
    }
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        ScrollView scroll=new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),
                i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());
            return i;
        });
        page=new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16),dp(14),dp(16),dp(24));
        page.setFocusableInTouchMode(true); scroll.addView(page); setContentView(scroll);
        add(row(text("PyUSB HID",25,NAVY,true),button("Инструкция",WHITE,GREEN,v->guide()),false),0);
        badge=text("",13,GREEN,true); badge.setLetterSpacing(0.055f);
        add(badge,16);
        status=text("",15,MUTED,false);
        status.setTextIsSelectable(true);
        add(status,6);
        check=button("Проверить",WHITE,GREEN,v->startSession(true));
        connect=button("Подключить",GREEN,WHITE,v->connectionButton());
        add(row(check,connect,true),10);
        paste=button("Вставить",0xffd5f3e8,GREEN,v->pasteText());
        add(row(text("Текст",18,NAVY,true),paste,false),12);
        code=new EditText(this);
        code.setHint("Вставь код из буфера");
        code.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE
            |InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS|InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        code.setSaveEnabled(false);
        code.setTextColor(WHITE); code.setHintTextColor(0xffafc6ce);
        code.setBackground(shape(NAVY,16)); code.setGravity(Gravity.TOP|Gravity.START);
        code.setTypeface(Typeface.MONOSPACE); code.setTextSize(15);
        code.setHorizontallyScrolling(true); code.setVerticalScrollBarEnabled(true);
        code.setPadding(dp(14),dp(14),dp(14),dp(14));
        code.setHeight(dp(Math.max(146,Math.min(280,getResources().getConfiguration().screenHeightDp/4))));
        code.setOnTouchListener((v,event)->{
            int a=event.getActionMasked();
            v.getParent().requestDisallowInterceptTouchEvent(a!=MotionEvent.ACTION_UP && a!=MotionEvent.ACTION_CANCEL);
            return false;
        });
        add(code,7);
        count=text("",13,MUTED,false);
        reset=button("Сначала",BG,GREEN,v->{cursor=0;updateCount();render();});
        add(row(count,reset,false),0);
        idle=new CheckBox(this); idle.setText("Автоотступы IDLE"); idle.setTextColor(INK);
        idle.setChecked(saved==null || saved.getBoolean("idle",true));
        speed=saved==null?1:saved.getInt("speed",1);
        pace=button(speeds[speed],WHITE,GREEN,v->{
            speed=(speed+1)%3; pace.setText(speeds[speed]);
        });
        add(row(idle,pace,false),0);
        layout=text("",14,INK,true); add(layout,12);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setProgressTintList(android.content.res.ColorStateList.valueOf(GREEN));
        add(progress,5);
        press=button("Удерживай для ввода",MINT,NAVY,v->{
            Toast.makeText(this,"Для ввода удерживай кнопку пальцем.",Toast.LENGTH_SHORT).show();
        });
        press.setTextSize(17); press.setMinHeight(dp(58));
        press.setFilterTouchesWhenObscured(true);
        press.setOnTouchListener(this::touch);
        add(press,7);
        add(text("Отпусти для паузы. Убедись, что на ПК открыт пустой редактор, а не Shell.",13,MUTED,false),9);
        py=button("Экспорт .py",WHITE,GREEN,v->save(false));
        txt=button("Экспорт .txt",WHITE,GREEN,v->save(true));
        add(row(py,txt,true),16);
        code.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int length,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int length){}
            public void afterTextChanged(Editable s){plan=null;cursor=0;updateCount();render();}
        });
        Object old=getLastNonConfigurationInstance();
        if (old instanceof String[]) {
            String[] data=(String[])old; code.setText(data[0]); pending=data[1];
        } else if (saved!=null) {
            code.setText(saved.getString("code",""));
            if (saved.getBoolean("saving",false)) pending=code.getText().toString();
        }
        page.requestFocus(); updateCount(); render();
        message("Для проверки ядра нужен Magisk. Печать начнётся только при удержании кнопки.",false);
    }
    @Override public Object onRetainNonConfigurationInstance() {
        return new String[]{code.getText().toString(),pending};
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (code.length()<180000) out.putString("code",code.getText().toString());
        out.putBoolean("saving",pending!=null);
        out.putInt("speed",speed); out.putBoolean("idle",idle.isChecked());
    }
    private void message(String s,boolean error) {
        status.setTextColor(error?RED:MUTED); status.setText(s);
        if(error) Toast.makeText(this,s,Toast.LENGTH_LONG).show();
    }
    private void enable(View v,boolean yes) { v.setEnabled(yes); v.setAlpha(yes?1f:0.48f); }
    private void updateCount() {
        Editable e=code.getText();
        int n=e.length()==0?0:1;
        for(int i=0;i<e.length();i++) if(e.charAt(i)=='\n') n++;
        count.setText("Строк "+n+"    ·    "+e.length()+" симв.");
        progress.setMax(plan==null?1:plan.length());
        progress.setProgress(cursor);
        if (plan!=null && cursor==plan.length()) layout.setText("Готово   ·   "+cursor+" из "+cursor);
        else if (plan!=null) layout.setText("На ПК нужна "+(plan.isRussian(cursor)?"RU":"EN (US)")+"   ·   "+cursor+" из "+plan.length());
        else layout.setText("Начни с EN (US)   ·   Caps Lock выключен");
    }
    private void render() {
        String[] titles={"USB  /  ВЫКЛЮЧЕНО","ПРОВЕРКА HID","ПОДКЛЮЧЕНИЕ","USB  /  ГОТОВО","ПЕЧАТЬ","ОТКЛЮЧЕНИЕ"};
        badge.setText(titles[state]);
        boolean editable=state!=TYPING;
        enable(code,editable); enable(paste,editable); enable(idle,editable); enable(pace,editable);
        enable(py,state==OFF); enable(txt,state==OFF); enable(reset,editable && cursor!=0);
        enable(check,state==OFF);
        enable(connect,state==OFF || state==READY || state==WAIT);
        connect.setText(state==OFF||state==CHECK?"Подключить":state==WAIT?"Отмена":"Отключить");
        boolean finished=plan!=null && cursor==plan.length();
        enable(press,state==TYPING || (state==READY && !finished && code.length()>0));
        press.setText(state==TYPING?"Отпусти для паузы":finished?"Ввод завершён":
            cursor==0?"Удерживай для ввода":"Удерживай для продолжения");
        if (state==TYPING) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    private void pasteText() {
        ClipData data=getSystemService(ClipboardManager.class).getPrimaryClip();
        CharSequence s=data==null||data.getItemCount()==0?null:data.getItemAt(0).getText();
        if(s==null || s.length()==0){message("В буфере обмена нет текста.",true);return;}
        if (code.length()==0) code.setText(s.toString());
        else new AlertDialog.Builder(this).setMessage("Заменить весь текст?")
            .setNegativeButton("Отмена",null).setPositiveButton("Вставить",(d,i)->code.setText(s.toString())).show();
    }
    private void connectionButton() {
        if (state!=OFF) { disconnect(); return; }
        new AlertDialog.Builder(this).setTitle("Включить USB-клавиатуру?")
            .setMessage("Только для компьютера, где тебе разрешён ввод. Заверши копирование файлов. USB ненадолго переподключится, затем к выбранному режиму добавится клавиатура. Для отключения вернись сюда и нажми «Отключить».")
            .setNegativeButton("Отмена",null)
            .setPositiveButton("Подключить",(d,i)->startSession(false)).show();
    }
    private String closeLink() {
        RootLink last=link; link=null;
        if(last!=null) try {last.close();}
        catch(Exception ex){return "Проверь USB. "+ex.getMessage();}
        return "";
    }
    private void deliver(long id, Runnable change) {
        ui.post(()->{ if(id==generation && !isDestroyed()) change.run(); });
    }
    private void failed(long id,Exception e) {
        String cleanup=closeLink();
        String error=e.getMessage()==null?e.toString():e.getMessage();
        deliver(id,()->{
            held=false; state=OFF; render(); updateCount();
            message(error+(cleanup.isEmpty()?"":"\n"+cleanup),true);
        });
    }
    private void startSession(boolean probe) {
        if (state!=OFF) return;
        final long id=++generation;
        final String apk=getApplicationInfo().sourceDir;
        state=probe?CHECK:WAIT; render();
        message(probe?"Проверяю root и поддержку HID без переключения USB…":"Жду разрешение Magisk и ответ компьютера…",false);
        worker.execute(()->{
            try {
                link=RootLink.open(apk);
                link.hello();
                if (id!=generation) {closeLink();return;}
                if (probe) {
                    link.check();
                    String problem=closeLink();
                    deliver(id,()->{
                        state=OFF; render();
                        message(problem.isEmpty()?"Ядро приняло описание клавиатуры. Подключи кабель к ПК и нажми «Подключить».":problem,!problem.isEmpty());
                    });
                    return;
                }
                link.connect();
                for(int i=0;i<55 && id==generation;i++) {
                    if(link.ready()) {
                        deliver(id,()->{
                            state=READY; render();
                            message("ПК настроил USB. Открой в IDLE пустой файл (Ctrl+N) и поставь курсор в начало.",false);
                            scheduleCheck(id);
                        });
                        return;
                    }
                    Thread.sleep(200);
                }
                if(id==generation) throw new IOException("ПК не настроил HID. Попробуй кабель для данных и режим MIDI.");
            } catch(Exception e) {failed(id,e);}
        });
    }
    private void scheduleCheck(long id) {
        ui.postDelayed(()->{
            if (id!=generation) return;
            if(state==TYPING) {scheduleCheck(id);return;}
            if(state!=READY) return;
            worker.execute(()->{
                if(id!=generation || link==null) return;
                try {
                    if(!link.ready()) throw new IOException("USB отключён или ПК приостановил порт.");
                    deliver(id,()->scheduleCheck(id));
                } catch(Exception e){failed(id,e);}
            });
        },1600);
    }
    private void disconnect() {
        if(state==OFF || state==CLOSING) return;
        held=false; final long id=++generation;
        state=CLOSING; render(); message("Возвращаю прежний режим USB…",false);
        worker.execute(()->{
            String problem=closeLink();
            deliver(id,()->{
                state=OFF;render();updateCount();
                message(problem.isEmpty()?"Сеанс закрыт. Можно отсоединить кабель.":problem,!problem.isEmpty());
            });
        });
    }
    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus); if(!focus) held=false;
    }
    @Override protected void onPause() { held=false;super.onPause(); }
    @Override protected void onStop() {
        if (state!=CHECK) disconnect();
        super.onStop();
    }
    @Override protected void onDestroy() {
        held=false; generation++; ui.removeCallbacksAndMessages(null);
        worker.execute(()->closeLink()); worker.shutdown(); super.onDestroy();
    }
    private boolean touch(View v,MotionEvent event) {
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN) {
            if (state!=READY || !hasWindowFocus() || !v.isEnabled()) return true;
            if ((event.getFlags() & (MotionEvent.FLAG_WINDOW_IS_OBSCURED|MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED))!=0) return true;
            try {
                if (plan==null) {
                    String value=code.getText().toString();
                    Transfer.encode(value);
                    plan=KeyText.prepareMixed(value,false);
                    updateCount();
                    if (plan.isRussian(0)) {
                        message("Сначала переключи ПК на RU, затем удерживай кнопку.",false);
                        return true;
                    }
                }
            } catch(IllegalArgumentException ex) {
                message(ex.getMessage()+" Для точной передачи используй .py.",true); return true;
            }
            if(cursor>=plan.length()) return true;
            if (code.hasFocus()) {
                getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .hideSoftInputFromWindow(code.getWindowToken(),0);
                page.requestFocus();
            }
            v.getParent().requestDisallowInterceptTouchEvent(true);
            held=true;
            state=TYPING;
            render();
            layout.setText("Старт через секунду   ·   "+(plan.isRussian(cursor)?"RU":"EN (US)"));
            final long id=generation;
            final KeyText text=plan;
            final int from=cursor;
            final int delay=new int[]{82,29,9}[speed];
            final boolean python=idle.isChecked();
            worker.execute(()->runText(id,text,from,delay,python));
        } else if (action!=MotionEvent.ACTION_MOVE || event.getPointerCount()!=1 ||
                event.getX()<0 || event.getY()<0 || event.getX()>=v.getWidth() || event.getY()>=v.getHeight()) {
            held=false;
            v.getParent().requestDisallowInterceptTouchEvent(false);
        }
        return true;
    }
    private void runText(long id,KeyText text,int from,int delay,boolean python) {
        int index=from;
        try {
            for(int i=0;i<50 && held && id==generation;i++) Thread.sleep(20);
            if(id!=generation) return;
            if(held && (link==null || !link.ready())) throw new IOException("USB недоступен. Проверь подключение.");
            boolean ru=text.isRussian(from);
            while(held && id==generation && index<text.length() && text.isRussian(index)==ru) {
                boolean enter=text.isEnter(index);
                link.type(text,index,python);
                index++;
                int done=index;
                deliver(id,()->{
                    cursor=done;
                    progress.setProgress(done);
                    layout.setText((ru?"RU":"EN (US)")+"   ·   "+done+" из "+text.length());
                });
                Thread.sleep(enter?Math.max(delay,40):delay);
            }
            final int end=index;
            deliver(id,()->{
                held=false; cursor=end;state=READY;
                render(); updateCount();
                if (end==text.length()) message("Клавиши отправлены. Проверь текст на ПК перед сохранением.",false);
                else if (text.isRussian(end)!=ru) {
                    String next=text.isRussian(end)?"RU":"EN (US)";
                    message("Пауза. Переключи ПК на "+next+" и снова удерживай кнопку.",false);
                    layout.setText("Переключи ПК на "+next+"   ·   "+end+" из "+text.length());
                } else if(end>from) message("Пауза. Для продолжения оставь курсор на месте.",false);
            });
        } catch(Exception e){failed(id,e);}
    }
    private void save(boolean asText) {
        String value=code.getText().toString();
        try { Transfer.encode(value); }
        catch(IllegalArgumentException ex){message(ex.getMessage(),true);return;}
        if(state!=OFF) {
            message("Сначала отключи клавиатуру, затем сохрани файл.",true); return;
        }
        String mime=android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension("py");
        Intent picker=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(asText?"text/plain":mime==null?"application/octet-stream":mime)
            .putExtra(Intent.EXTRA_TITLE,asText?"main.txt":"main.py")
            .putExtra(Intent.EXTRA_LOCAL_ONLY,true);
        pending=value;
        try {startActivityForResult(picker,20);}
        catch(ActivityNotFoundException ex){pending=null;message("Не удалось открыть выбор папки.",true);}
    }
    @Override protected void onActivityResult(int request,int result,Intent intent) {
        super.onActivityResult(request,result,intent);
        if(request!=20) return;
        String snapshot=pending; pending=null;
        if(result!=RESULT_OK || intent==null || intent.getData()==null) return;
        if(snapshot==null || snapshot.length()==0) {message("Текст не сохранился. Повтори экспорт.",true);return;}
        final Uri target=intent.getData();
        worker.execute(()->{
            try {
                try(OutputStream out=getContentResolver().openOutputStream(target,"w")){
                    if(out==null) throw new IOException();
                    out.write(Transfer.encode(snapshot));
                }
                ui.post(()->{if(!isDestroyed()) message("Файл сохранён на телефоне.",false);});
            } catch(Exception ex) {
                ui.post(()->{if(!isDestroyed()) message("Ошибка записи. Проверь папку и свободное место.",true);});
            }
        });
    }
    private void guide() {
        ScrollView box=new ScrollView(this);
        LinearLayout body=new LinearLayout(this);
        body.setPadding(dp(22),dp(8),dp(22),dp(16));
        body.setOrientation(LinearLayout.VERTICAL); box.addView(body);
        section(body,"1. Проверка на телефоне",
            "Нужны root в Magisk и поддержка USB HID в ядре. Нажми «Проверить» и разреши root для PyUSB HID. Проверка создаёт и удаляет пробный интерфейс без отправки клавиш. На POCO без root доступны только файлы.");
        section(body,"2. Подключение",
            "Используй ПК, где разрешена внешняя клавиатура. Подключи кабель для данных, заверши копирование файлов. На телефоне в настройках USB лучше выбрать MIDI, чтобы не открывать доступ к файлам. Отладка USB не нужна.\n\n"+
            "Нажми «Подключить». Режим USB временно переподключится. Дождись «USB / ГОТОВО». Не меняй USB-режим во время работы.");
        section(body,"3. Пробный ввод",
            "В IDLE нажми Ctrl+N, чтобы открыть новый файл. Курсор должен быть в начале пустого редактора. Не используй Shell или терминал. Включи на ПК английскую раскладку US без Caps Lock.\n\n"+
            "Для пробы введи на телефоне abc_123 и удерживай кнопку ввода. Через секунду пойдёт текст. Отпусти для паузы. Телефон не видит окно и раскладку ПК, поэтому следи за курсором. Перед следующим текстом открой новый пустой файл.");
        section(body,"4. Перенос кода",
            "Копируй только код без оформления Markdown. Нажми «Вставить». При смене языка приложение остановится. Переключи раскладку на ПК, затем снова удерживай кнопку. Доступны US и русская ЙЦУКЕН. Если пропадают буквы, выбери «Медленно».\n\n"+
            "Для IDLE оставь флажок автоотступов. После Enter приложение выделяет автоматический отступ через Shift+Home и вводит свой. В простом редакторе без автоотступов сними флажок. Табуляция разворачивается до следующей позиции, кратной четырём. IDLE может убрать пробелы в конце строки или добавить их после последнего Enter.");
        section(body,"5. Завершение",
            "Проверь результат. Для повторного ввода нажми «Сначала». «Отключить» завершает сеанс и возвращает прежний USB-режим. При сворачивании приложения сеанс тоже закрывается.\n\n"+
            "Если режим не восстановился, отсоедини кабель, выбери прежнюю функцию USB или перезагрузи телефон. Если HID недоступен или нужны любые символы и точные пробелы, нажми «Экспорт .py» или «Экспорт .txt» и скопируй файл с телефона по USB.");
        new AlertDialog.Builder(this).setTitle("Как печатать по USB").setView(box)
            .setPositiveButton("Понятно",null).show();
    }
    private void section(LinearLayout body,String title,String desc) {
        TextView h=text(title,17,GREEN,true); h.setPadding(0,dp(16),0,dp(8)); body.addView(h);
        TextView p=text(desc,15,NAVY,false);p.setLineSpacing(dp(2),1);body.addView(p);
    }
}
