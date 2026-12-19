package com.m8ax.cifras;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import java.util.ArrayDeque;
import java.util.Calendar;
import java.util.Locale;

public class MainActivity extends Activity {
    private TextView titulo, velocidad, stats, viaje, cuentaCab, pasosIzq, pasosDer;
    private RelojView reloj;
    private EditText[] campos = new EditText[6];
    private EditText objetivo;
    private Button btnPausa, btnHilos, btnAleat;
    private TextView nota;
    private int cifras = 2; // se queda elegido: aleatorio y automatico lo usan
    private int maxHilos = 1, hilos = 1;
    private boolean pausado = false, auto = true;
    private Handler h = new Handler(Looper.getMainLooper());
    // Ventana real de 5 s: los contadores llegan en lotes por hilo,
    // medir en 150 ms daba saltos de 1.500 a 4.000 OBJ/S sin ser verdad.
    private final ArrayDeque<long[]> muestras = new ArrayDeque<>();
    private double rate = 0, nodosRate = 0, charsRate = 0, ultimaCharsRateValida = 0;
    private long ultimaCuentaMs = 0;
    private String ultVel = "", ultStats = "", ultViaje = "", ultCab = "", ultIzq = "", ultDer = "";
    // Solo se toca el texto si cambia: setText en cada tick redibuja y va a trompicones.
    private static String pon(TextView t, String nuevo, String viejo) {
        if (!nuevo.equals(viejo)) t.setText(nuevo);
        return nuevo;
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private TextView tv(String s, float size, int color) {
        TextView t = new TextView(this); t.setText(s); t.setTextSize(size);
        t.setTextColor(color); t.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        t.setIncludeFontPadding(false); return t;
    }
    private Button btn(String s) {
        Button b = new Button(this); b.setText(s); b.setTextSize(15);
        b.setAllCaps(false); b.setTextColor(Color.BLACK); GradientDrawable bg=new GradientDrawable(); bg.setColor(Color.CYAN); bg.setCornerRadius(dp(10)); b.setBackground(bg);
        b.setTypeface(Typeface.MONOSPACE, Typeface.BOLD); b.setIncludeFontPadding(false);
        b.setPadding(dp(2), 0, dp(2), 0); b.setMinHeight(0); b.setMinimumHeight(0);
        b.setSingleLine(true); b.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(52), 1);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3)); b.setLayoutParams(lp); return b;
    }
    private EditText campo(String s) {
        EditText e = new EditText(this); e.setText(s); e.setTextSize(19);
        e.setTextColor(Color.YELLOW); GradientDrawable bg=new GradientDrawable(); bg.setColor(Color.rgb(18,24,32)); bg.setCornerRadius(dp(10)); bg.setStroke(dp(1),Color.rgb(0,120,140)); e.setBackground(bg);
        e.setGravity(Gravity.CENTER); e.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        e.setIncludeFontPadding(false); e.setPadding(dp(2), 0, dp(2), 0);
        e.setInputType(InputType.TYPE_CLASS_NUMBER); e.setSelectAllOnFocus(true);
        e.setSingleLine(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(50), 1);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3)); e.setLayoutParams(lp); return e;
    }
    // Largo acotado siempre: ni con totales enormes crece la linea.
    private static String compacto(long v) {
        if (v < 0) return "-" + compacto(-v);
        if (v < 1000) return "" + v;
        String[] sufijos = {"k", "M", "G", "T", "P", "E"};
        double n = v; int i = -1;
        while (n >= 1000 && i < sufijos.length - 1) { n /= 1000; i++; }
        return String.format(Locale.US, i == 0 ? "%.1f %s" : "%.2f %s", n, sufijos[i])
            .replace('.', ',');
    }
    // Exacto mientras cabe de sobra; compacto al crecer, para no recortar nunca.
    private static String cuenta(long v) {
        return v < 1000000 ? miles(v) : compacto(v);
    }
    private static String miles(long v) {
        return String.format(Locale.GERMANY, "%,d", v);
    }
    private static String decimal(double v, int dec) {
        return String.format(Locale.US, "%." + dec + "f", v).replace('.', ',');
    }
    private static String duracion(double seg) {
        if (!(seg >= 0) || Double.isInfinite(seg)) return "—";
        long total = Math.round(seg);
        long d = total / 86400, h = (total % 86400) / 3600;
        long m = (total % 3600) / 60, s = total % 60;
        return cuenta(d) + "d " + String.format(Locale.US, "%02dh %02dm %02ds", h, m, s);
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        maxHilos = Math.max(1, Runtime.getRuntime().availableProcessors());
        hilos = getSharedPreferences("m8ax_cifras", MODE_PRIVATE).getInt("hilos", maxHilos);
        hilos = Math.max(1, Math.min(maxHilos, hilos));
        cifras = getSharedPreferences("m8ax_cifras", MODE_PRIVATE).getInt("cifras", 2);
        cifras = Math.max(2, Math.min(5, cifras));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(Color.BLACK);
        root.setPadding(dp(12), dp(6), dp(12), dp(6));

        LinearLayout cab = new LinearLayout(this); cab.setGravity(Gravity.CENTER_VERTICAL);
        titulo = tv("M8AX BENCHMARK CIFRAS", 23, Color.CYAN);
        titulo.setSingleLine(true); titulo.setEllipsize(TextUtils.TruncateAt.END);
        cab.addView(titulo, new LinearLayout.LayoutParams(0, dp(40), 1));
        velocidad = tv("0 OBJ/S", 25, Color.CYAN);
        velocidad.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        velocidad.setSingleLine(true);
        cab.addView(velocidad, new LinearLayout.LayoutParams(dp(230), dp(40)));
        root.addView(cab, new LinearLayout.LayoutParams(-1, dp(40)));

        stats = tv("Iniciando…\n", 15, Color.GREEN);
        stats.setLines(2); stats.setMaxLines(2);
        stats.setAutoSizeTextTypeUniformWithConfiguration(10, 15, 1, TypedValue.COMPLEX_UNIT_SP);
        root.addView(stats, new LinearLayout.LayoutParams(-1, dp(40)));

        viaje = tv("Escritas Seguidas A 2,5 mm Por Carácter\n\n\n", 13, Color.YELLOW);
        viaje.setLines(4); viaje.setMaxLines(4);
        viaje.setAutoSizeTextTypeUniformWithConfiguration(9, 13, 1, TypedValue.COMPLEX_UNIT_SP);
        root.addView(viaje, new LinearLayout.LayoutParams(-1, dp(70)));

        // La linea de los 6 numeros y el objetivo, 1 punto mas pequeña, que se cortaba.
        cuentaCab = tv("", 15, Color.WHITE);
        cuentaCab.setSingleLine(true); cuentaCab.setEllipsize(TextUtils.TruncateAt.END);
        cuentaCab.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(cuentaCab, new LinearLayout.LayoutParams(-1, dp(24)));
        LinearLayout pasosFila = new LinearLayout(this);
        pasosIzq = tv("", 19, Color.WHITE);
        pasosIzq.setLines(3); pasosIzq.setMaxLines(3);
        pasosIzq.setLineSpacing(0, 1.05f);
        pasosDer = tv("", 19, Color.WHITE);
        pasosDer.setLines(3); pasosDer.setMaxLines(3);
        pasosDer.setLineSpacing(0, 1.05f);
        pasosFila.addView(pasosIzq, new LinearLayout.LayoutParams(0, -1, 1));
        pasosFila.addView(pasosDer, new LinearLayout.LayoutParams(0, -1, 1));
        // Mi reloj a la derecha, en el centro y en su hueco, que no lo pisen
        // los numeros y que el reloj no pise los pasos.
        reloj = new RelojView();
        reloj.setContentDescription("Reloj analogico: velocidad de cuentas, 24 horas, hora, minutos y segundos");
        pasosFila.addView(reloj, new LinearLayout.LayoutParams(dp(112), -1));
        root.addView(pasosFila, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout fila = new LinearLayout(this);
        for (int i = 0; i < 6; i++) {
            campos[i] = campo("" + (1 + (int)(Math.random() * maximo(cifras))));
            fila.addView(campos[i]);
        }
        objetivo = campo("" + (1 + (int)(Math.random() * maximo(cifras + 1))));
        objetivo.setTextColor(Color.CYAN); fila.addView(objetivo);
        root.addView(fila, new LinearLayout.LayoutParams(-1, dp(54)));

        nota = tv(textoNota(), 14, Color.GRAY);
        nota.setSingleLine(true); nota.setEllipsize(TextUtils.TruncateAt.END);
        nota.setGravity(Gravity.CENTER); nota.setTranslationY(2);
        root.addView(nota, new LinearLayout.LayoutParams(-1, dp(20)));

        LinearLayout botones = new LinearLayout(this);
        Button btnAuto = btn("Automático");
        Button btnManual = btn("Resolver Manual");
        btnPausa = btn("Pausa");
        btnAleat = btn("Aleatorio: " + cifras);
        btnHilos = btn("Hilos: " + hilos);
        botones.addView(btnAuto); botones.addView(btnManual);
        botones.addView(btnPausa); botones.addView(btnAleat); botones.addView(btnHilos);
        root.addView(botones, new LinearLayout.LayoutParams(-1, dp(56)));
        setContentView(root);

        btnAuto.setOnClickListener(v -> { auto = true; pausado = false; btnPausa.setText("Pausa");
            muestras.clear(); rate = 0; nodosRate = 0; charsRate = 0; ultimaCharsRateValida = 0;
            ultimaCuentaMs = 0; Native.setDigits(cifras); Native.startAuto(); });
        btnManual.setOnClickListener(v -> resolverManual());
        btnPausa.setOnClickListener(v -> { pausado = !pausado; Native.pause(pausado);
            // Al seguir, ventana limpia: la velocidad se mide desde ahi.
            muestras.clear(); rate = 0; nodosRate = 0; charsRate = 0; ultimaCuentaMs = 0;
            btnPausa.setText(pausado ? "Seguir" : "Pausa"); });
        btnAleat.setOnClickListener(v -> {
            final String[] opciones = {"2 Cifras, Objetivo 3", "3 Cifras, Objetivo 4",
                "4 Cifras, Objetivo 5", "5 Cifras, Objetivo 6"};
            new AlertDialog.Builder(this)
                .setTitle("Aleatorio")
                .setSingleChoiceItems(opciones, cifras - 2, (d, cual) -> {
                    cifras = cual + 2;
                    getSharedPreferences("m8ax_cifras", MODE_PRIVATE)
                        .edit().putInt("cifras", cifras).apply();
                    btnAleat.setText("Aleatorio: " + cifras);
                    nota.setText(textoNota());
                    Native.setDigits(cifras);
                    for (int i = 0; i < 6; i++)
                        campos[i].setText("" + (1 + (int)(Math.random() * maximo(cifras))));
                    objetivo.setText("" + (1 + (int)(Math.random() * maximo(cifras + 1))));
                    d.dismiss();
                    resolverManual();
                })
                .show();
        });
        btnHilos.setOnClickListener(v -> {
            String[] opciones = new String[maxHilos];
            for (int i = 0; i < maxHilos; i++)
                opciones[i] = (i + 1) + (i == 0 ? " Hilo" : " Hilos");
            new AlertDialog.Builder(this)
                .setTitle("Hilos ( Máximo " + maxHilos + " )")
                .setSingleChoiceItems(opciones, hilos - 1, (d, cual) -> {
                    hilos = cual + 1;
                    getSharedPreferences("m8ax_cifras", MODE_PRIVATE)
                        .edit().putInt("hilos", hilos).apply();
                    btnHilos.setText("Hilos: " + hilos);
                    muestras.clear(); rate = 0; nodosRate = 0; charsRate = 0;
                    Native.setThreads(hilos);
                    d.dismiss();
                })
                .show();
        });
        Native.setThreads(hilos);
        Native.setDigits(cifras);
        Native.startAuto();
        h.postDelayed(this::tick, 50);
    }
    private void resolverManual() {
        long[] nums = new long[6];
        for (int i = 0; i < 6; i++) nums[i] = valor(campos[i], 99999);
        long t = valor(objetivo, 999999);
        auto = false; pausado = false; btnPausa.setText("Pausa");
        Native.solveManual(nums, t);
    }
    private long valor(EditText e, long max) {
        try { long v = Long.parseLong(e.getText().toString().trim());
            return Math.max(1, Math.min(max, v)); } catch (Exception ex) { return 1; }
    }
    private static int maximo(int digitos) {
        int m = 1; for (int i = 0; i < digitos; i++) m *= 10; return m - 1;
    }
    private String textoNota() {
        return "Abajo: 6 Números De Hasta " + cifras
            + " Cifras · Objetivo En Cian De Hasta " + (cifras + 1);
    }
    private void tick() {
        // el reloj se redibuja en cada tick, los pasos van mas despacio
        if (reloj != null) reloj.invalidate();
        try {
            String[] p = Native.state().split("\\|", -1);
            long total = Long.parseLong(p[2]), exactas = Long.parseLong(p[3]);
            long nodos = Long.parseLong(p[4]); long chars = Long.parseLong(p[11]);
            double seg = Double.parseDouble(p[5]), ms = Double.parseDouble(p[6]);
            long ahora = SystemClock.elapsedRealtime();
            if (auto && !pausado) {
                if (!muestras.isEmpty() && total < muestras.peekLast()[1]) muestras.clear();
                muestras.addLast(new long[]{ahora, total, nodos, chars});
                while (muestras.size() > 1 && ahora - muestras.peekFirst()[0] > 5000)
                    muestras.pollFirst();
                long[] vieja = muestras.peekFirst();
                long dt = ahora - vieja[0];
                if (dt >= 500) {
                    rate = (total - vieja[1]) * 1000.0 / dt;
                    nodosRate = (nodos - vieja[2]) * 1000.0 / dt;
                    charsRate = (chars - vieja[3]) * 1000.0 / dt;
                }
            } else {
                muestras.clear(); rate = 0; nodosRate = 0; charsRate = 0;
            }
            if (auto && !pausado && charsRate >= 100) ultimaCharsRateValida = charsRate;
            long fallos = Math.max(0, total - exactas);
            double pct = total > 0 ? 100.0 * exactas / total : 0;
            double pctFallos = total > 0 ? 100.0 * fallos / total : 0;
            ultVel = pon(velocidad, cuenta(Math.round(rate)) + " OBJ/S", ultVel);
            ultStats = pon(stats, p[0] + (pausado ? " (Pausado)" : "") + " · Hilos " + p[1]
                + " · Total " + cuenta(total) + " · Exactas " + cuenta(exactas) + " "
                + String.format(Locale.US, "%.1f%%", pct).replace('.', ',') + " · Fallos "
                + cuenta(fallos) + " "
                + String.format(Locale.US, "%.1f%%", pctFallos).replace('.', ',')
                + "\nNodos " + compacto(nodos) + " (" + compacto(Math.round(nodosRate)) + "/s)"
                + " · Tiempo " + duracion(seg)
                + (auto ? "" : " · Última " + (ms < 1000
                    ? String.format(Locale.US, "%.2f ms", ms).replace('.', ',')
                    : compacto(Math.round(ms)) + " ms")), ultStats);
            double km = chars * 0.0000025;
            double charsViaje = (auto && !pausado && charsRate >= 100) ? charsRate : ultimaCharsRateValida;
            double kmh = charsViaje * 0.0000025 * 3600;
            double kms = charsViaje * 0.0000025;
            ultViaje = pon(viaje, "Escritas Seguidas A 2,5 mm Por Carácter: "
                + (km < 100 ? decimal(km, 2) : cuenta(Math.round(km))) + " km · "
                + (charsViaje >= 100 ? cuenta(Math.round(kmh)) + " km/h" : "-- km/h")
                + "\nDar La Vuelta A La Luna, Circunferencia 10.921 km, En "
                + (kms > 0 ? duracion(10921 / kms) : "--")
                + "\nDar La Vuelta A La Tierra, Circunferencia 40.075 km, En "
                + (kms > 0 ? duracion(40075 / kms) : "--")
                + "\nLlegar A La Luna ( 384.400 km ) En "
                + (kms > 0 ? duracion(384400 / kms) : "--"), ultViaje);
            if (auto && !pausado && ahora - ultimaCuentaMs < 600) {
                h.postDelayed(this::tick, 50); return;
            }
            ultimaCuentaMs = ahora;
            String pasos = p.length > 12 ? p[12].trim() : "";
            String[] lineas = pasos.isEmpty() ? new String[0] : pasos.split("\n");
            long dif = 0;
            try { dif = Math.abs(Long.parseLong(p[7]) - Long.parseLong(p[8])); } catch (Exception ignored2) {}
            ultCab = pon(cuentaCab, "Números " + p[10] + "  Objetivo " + p[7]
                + "  Valor " + p[8] + "  Dif " + miles(dif)
                + ("1".equals(p[9]) ? "  EXACTO" : "  Cerca"), ultCab);
            StringBuilder izq = new StringBuilder(), der = new StringBuilder();
            for (int i = 0; i < 3; i++) {
                if (i > 0) izq.append("\n");
                izq.append(i < lineas.length ? (i + 1) + ". " + lineas[i] : " ");
            }
            for (int i = 3; i < 5; i++) {
                if (i > 3) der.append("\n");
                der.append(i < lineas.length ? (i + 1) + ". " + lineas[i] : " ");
            }
            der.append("\n ");
            ultIzq = pon(pasosIzq, izq.toString(), ultIzq);
            ultDer = pon(pasosDer, der.toString(), ultDer);
        } catch (Exception ignored) {}
        h.postDelayed(this::tick, 50);
    }
    @Override protected void onDestroy() { Native.stop(); super.onDestroy(); }
    // Mi reloj de 5 agujas. La cian con flecha es la velocidad en OBJ/S,
    // en logaritmica porque con 2 cifras voy a miles y con 5 a cientos y
    // en lineal una de las dos no se moveria. La magenta es la hora en
    // 24h, una vuelta al dia. Y luego las de siempre: horas, minutos y
    // el segundero amarillo suave, que se vea vivo. En pausa la cian a cero.
    private class RelojView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint texto = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path flecha = new Path();
        RelojView() {
            super(MainActivity.this);
            setClickable(false); setFocusable(false);
            texto.setTypeface(Typeface.MONOSPACE);
            texto.setTextAlign(Paint.Align.CENTER);
        }
        private float x(float cx, float r, double grados) {
            return cx + (float)(r * Math.sin(Math.toRadians(grados)));
        }
        private float y(float cy, float r, double grados) {
            return cy - (float)(r * Math.cos(Math.toRadians(grados)));
        }
        private void aguja(Canvas c, float cx, float cy, double grados,
                           float largo, float cola, float grosor, int color,
                           boolean conFlecha, float r) {
            p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(grosor); p.setColor(color);
            c.drawLine(x(cx, -cola, grados), y(cy, -cola, grados),
                       x(cx, largo, grados), y(cy, largo, grados), p);
            if (conFlecha) {
                float punta = largo + r * 0.08f, base = largo - r * 0.03f;
                float ancho = r * 0.07f;
                // la punta de la flecha, a los dos lados de la aguja
                double rad = Math.toRadians(grados);
                float bx = x(cx, base, grados), by = y(cy, base, grados);
                float px = (float)(ancho * Math.cos(rad)), py = (float)(ancho * Math.sin(rad));
                flecha.reset();
                flecha.moveTo(x(cx, punta, grados), y(cy, punta, grados));
                flecha.lineTo(bx + px, by + py);
                flecha.lineTo(bx - px, by - py);
                flecha.close();
                p.setStyle(Paint.Style.FILL); p.setColor(color);
                c.drawPath(flecha, p);
            }
        }
        private void numero(Canvas c, String s, float cx, float cy, float r,
                            double grados, float tam, int color) {
            texto.setTextSize(tam);
            texto.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
            Paint.FontMetrics fm = texto.getFontMetrics();
            // con borde negro, que encima del arco se lee mejor
            float tx = x(cx, r, grados);
            float ty = y(cy, r, grados) - (fm.ascent + fm.descent) / 2;
            texto.setStyle(Paint.Style.STROKE);
            texto.setStrokeWidth(Math.max(2, tam * 0.18f));
            texto.setColor(Color.BLACK);
            c.drawText(s, tx, ty, texto);
            texto.setStyle(Paint.Style.FILL); texto.setColor(color);
            c.drawText(s, tx, ty, texto);
        }
        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            float r = Math.min(getWidth(), getHeight()) / 2f - dp(3);
            if (r < dp(18)) return;
            // la esfera, como mis demas pantallas: fondo oscuro y borde cian
            p.setStyle(Paint.Style.FILL); p.setColor(Color.rgb(7, 17, 27));
            c.drawCircle(cx, cy, r, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(2));
            p.setColor(Color.CYAN); c.drawCircle(cx, cy, r, p);
            p.setStrokeWidth(Math.max(1, dp(1) / 2));
            p.setColor(Color.argb(90, 0, 255, 255));
            c.drawCircle(cx, cy, r * 0.93f, p);
            // el arco cian, hasta donde llega la velocidad
            double vel = (auto && !pausado) ? Math.max(0, rate) : 0;
            double gVel = vel <= 0 ? 0
                : Math.min(360, 360 * Math.log10(vel + 1) / 5);
            if (gVel > 1) {
                p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeWidth(r * 0.05f);
                p.setColor(Color.argb(100, 0, 255, 255));
                RectF arco = new RectF(cx - r * 0.90f, cy - r * 0.90f,
                                       cx + r * 0.90f, cy + r * 0.90f);
                c.drawArc(arco, -90, (float)gVel, false, p);
            }
            // las rayitas de los minutos
            for (int i = 0; i < 60; i++) {
                boolean hora = i % 5 == 0;
                p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeWidth(hora ? dp(2) : Math.max(1, dp(1) / 2));
                p.setColor(hora ? Color.WHITE : Color.argb(130, 160, 220, 235));
                float desde = r * (hora ? 0.86f : 0.90f);
                c.drawLine(x(cx, desde, i * 6), y(cy, desde, i * 6),
                           x(cx, r * 0.96f, i * 6), y(cy, r * 0.96f, i * 6), p);
            }
            // los puntos de la escala cian
            p.setStyle(Paint.Style.FILL); p.setColor(Color.CYAN);
            for (int i = 1; i <= 5; i++)
                c.drawCircle(x(cx, r * 0.79f, i * 72), y(cy, r * 0.79f, i * 72),
                             Math.max(1.5f, r * 0.025f), p);
            // los numeros de las agujas normales
            numero(c, "12", cx, cy, r * 0.60f, 0, r * 0.21f, Color.WHITE);
            numero(c, "3", cx, cy, r * 0.60f, 90, r * 0.21f, Color.WHITE);
            numero(c, "6", cx, cy, r * 0.60f, 180, r * 0.21f, Color.WHITE);
            numero(c, "9", cx, cy, r * 0.60f, 270, r * 0.21f, Color.WHITE);
            // y la escala rotulada, que sin rotulos la gente no sabe que
            // marca la aguja azul ni donde cae cada velocidad
            String[] escala = {"10", "100", "1k", "10k", "100k"};
            for (int i = 0; i < escala.length; i++)
                numero(c, escala[i], cx, cy, r * 0.79f, (i + 1) * 72,
                       r * 0.115f, Color.CYAN);
            int magenta = Color.rgb(255, 64, 255);
            numero(c, "24H", cx, cy - r * 0.32f, 0, 0, r * 0.14f, magenta);
            numero(c, "OBJ/S", cx, cy + r * 0.26f, 0, 0, r * 0.14f, Color.CYAN);
            numero(c, "M8AX", cx, cy + r * 0.42f, 0, 0, r * 0.11f,
                   Color.rgb(0, 200, 220));
            // con milisegundos, que el segundero barra y no vaya a saltos
            Calendar cal = Calendar.getInstance();
            double seg = cal.get(Calendar.SECOND)
                + cal.get(Calendar.MILLISECOND) / 1000.0;
            double min = cal.get(Calendar.MINUTE) + seg / 60;
            double hor = cal.get(Calendar.HOUR) + min / 60;
            double hor24 = cal.get(Calendar.HOUR_OF_DAY) + min / 60;
            aguja(c, cx, cy, hor24 * 15, r * 0.54f, r * 0.15f, dp(3), magenta, true, r);
            aguja(c, cx, cy, hor * 30, r * 0.48f, r * 0.13f, dp(4), Color.WHITE, false, r);
            aguja(c, cx, cy, min * 6, r * 0.70f, r * 0.15f, dp(3),
                  Color.rgb(220, 245, 255), false, r);
            aguja(c, cx, cy, gVel, r * 0.68f, r * 0.17f, dp(3), Color.CYAN, true, r);
            aguja(c, cx, cy, seg * 6, r * 0.82f, r * 0.22f,
                  Math.max(1.5f, dp(1)), Color.YELLOW, false, r);
            // el centro, y a correr
            p.setStyle(Paint.Style.FILL); p.setColor(Color.CYAN);
            c.drawCircle(cx, cy, r * 0.075f, p);
            p.setColor(Color.BLACK);
            c.drawCircle(cx, cy, r * 0.035f, p);
        }
    }
}

