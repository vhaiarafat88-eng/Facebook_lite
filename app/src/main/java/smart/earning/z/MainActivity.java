package smart.earning.z;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.GestureDescription;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

public class MainActivity extends Activity {

    private EditText etApiKey, etCustomPassword, etManualRange;
    private RadioButton rbMale;
    private Button tabAuto, tabPanel, tabOtp;
    private Button btnAccessibility, btnOverlay, btnStartOverlay, btnStopOverlay;
    private Button btnSetRange, btnGetNum, btnDelAll;
    private TextView tvActiveRange, tvPanelStatus;
    private View viewAuto, viewPanel, viewOtp;
    private GridLayout gridRanges;
    private LinearLayout listConsole, listSavedOtp;

    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private int currentTab = 0;

    private final Runnable panelPoller = new Runnable() {
        @Override
        public void run() {
            if (currentTab == 1) {
                refreshPanelData();
                uiHandler.postDelayed(this, 4000);
            }
        }
    };

    private final Runnable timerPoller = new Runnable() {
        @Override
        public void run() {
            if (currentTab == 2) {
                renderSavedList();
                uiHandler.postDelayed(this, 1000);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tabAuto = findViewById(R.id.tabAuto);
        tabPanel = findViewById(R.id.tabPanel);
        tabOtp = findViewById(R.id.tabOtp);
        viewAuto = findViewById(R.id.viewAuto);
        viewPanel = findViewById(R.id.viewPanel);
        viewOtp = findViewById(R.id.viewOtp);

        etApiKey = findViewById(R.id.etApiKey);
        etCustomPassword = findViewById(R.id.etCustomPassword);
        etManualRange = findViewById(R.id.etManualRange);
        rbMale = findViewById(R.id.rbMale);
        tvActiveRange = findViewById(R.id.tvActiveRange);
        tvPanelStatus = findViewById(R.id.tvPanelStatus);
        gridRanges = findViewById(R.id.gridRanges);
        listConsole = findViewById(R.id.listConsole);
        listSavedOtp = findViewById(R.id.listSavedOtp);

        btnAccessibility = findViewById(R.id.btnAccessibility);
        btnOverlay = findViewById(R.id.btnOverlay);
        btnStartOverlay = findViewById(R.id.btnStartOverlay);
        btnStopOverlay = findViewById(R.id.btnStopOverlay);
        btnSetRange = findViewById(R.id.btnSetRange);
        btnGetNum = findViewById(R.id.btnGetNum);
        btnDelAll = findViewById(R.id.btnDelAll);

        etApiKey.setText(NumberPanel.getApiKey(this));
        etManualRange.setText(NumberPanel.getSelectedRange(this));
        updateActiveRangeLabel();

        tabAuto.setOnClickListener(v -> switchTab(0));
        tabPanel.setOnClickListener(v -> switchTab(1));
        tabOtp.setOnClickListener(v -> switchTab(2));

        btnAccessibility.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        btnOverlay.setOnClickListener(v -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
            }
        });

        btnStartOverlay.setOnClickListener(v -> {
            NumberPanel.setApiKey(this, etApiKey.getText().toString());
            if (AutoService.instance == null) {
                Toast.makeText(this, "আগে Accessibility Permission চালু করুন!", Toast.LENGTH_LONG).show();
                return;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "আগে Overlay Permission চালু করুন!", Toast.LENGTH_LONG).show();
                return;
            }
            String pass = etCustomPassword.getText().toString().trim();
            AutoService.targetPassword = pass.isEmpty() ? "P@ssword2026!" : pass;
            AutoService.selectedGender = rbMale.isChecked() ? "Male" : "Female";
            AutoService.instance.showFloatingButton();
            Toast.makeText(this, "ফ্লোটিং বাটন চালু হয়েছে!", Toast.LENGTH_SHORT).show();
        });

        btnStopOverlay.setOnClickListener(v -> {
            if (AutoService.instance != null) {
                AutoService.instance.removeFloatingButton();
                Toast.makeText(this, "ফ্লোটিং বাটন সরানো হয়েছে!", Toast.LENGTH_SHORT).show();
            }
        });

        btnSetRange.setOnClickListener(v -> {
            String r = etManualRange.getText().toString().trim().toUpperCase(Locale.US);
            etManualRange.setText(r);
            if (!NumberPanel.isValidRange(r)) {
                Toast.makeText(this, "কমপক্ষে ২টি X থাকতে হবে (যেমন: 26134XXXXXX)", Toast.LENGTH_SHORT).show();
                return;
            }
            NumberPanel.setSelectedRange(this, r);
            updateActiveRangeLabel();
            Toast.makeText(this, "Range সেভ হয়েছে: " + r, Toast.LENGTH_SHORT).show();
        });

        btnGetNum.setOnClickListener(v -> fetchNumberManual());

        btnDelAll.setOnClickListener(v -> {
            NumberPanel.deleteAllSaved(this);
            renderSavedList();
            Toast.makeText(this, "সব নম্বর মুছে ফেলা হয়েছে", Toast.LENGTH_SHORT).show();
        });
    }

    private void switchTab(int idx) {
        currentTab = idx;
        uiHandler.removeCallbacks(panelPoller);
        uiHandler.removeCallbacks(timerPoller);

        viewAuto.setVisibility(idx == 0 ? View.VISIBLE : View.GONE);
        viewPanel.setVisibility(idx == 1 ? View.VISIBLE : View.GONE);
        viewOtp.setVisibility(idx == 2 ? View.VISIBLE : View.GONE);

        tabAuto.setBackgroundColor(Color.parseColor(idx == 0 ? "#008800" : "#333333"));
        tabPanel.setBackgroundColor(Color.parseColor(idx == 1 ? "#008800" : "#333333"));
        tabOtp.setBackgroundColor(Color.parseColor(idx == 2 ? "#008800" : "#333333"));

        NumberPanel.setApiKey(this, etApiKey.getText().toString());
        if (idx == 1) uiHandler.post(panelPoller);
        if (idx == 2) uiHandler.post(timerPoller);
    }

    private void updateActiveRangeLabel() {
        String r = NumberPanel.getSelectedRange(this);
        String label = r.isEmpty() ? "(Auto Live FB)" : (NumberPanel.CountryLookup.lookup(r) + " " + r);
        tvActiveRange.setText("Active Range: " + label);
        tvPanelStatus.setText("Selected: " + label);
    }

    private void fetchNumberManual() {
        NumberPanel.setApiKey(this, etApiKey.getText().toString());
        btnGetNum.setEnabled(false);
        btnGetNum.setText("...");
        new Thread(() -> {
            String digits = NumberPanel.getNumber(getApplicationContext(), NumberPanel.getSelectedRange(this));
            uiHandler.post(() -> {
                btnGetNum.setEnabled(true);
                btnGetNum.setText("GET NUM");
                if (digits != null) {
                    NumberPanel.copyToClipboard(getApplicationContext(), "+" + digits);
                    NumberPanel.addSavedNumber(getApplicationContext(), digits);
                    NumberPanel.startOtpWatcher(getApplicationContext(), digits, this::renderSavedList);
                    Toast.makeText(this, "✅ +" + digits + " (কপি ও OTP মনিটরিং চালু)", Toast.LENGTH_LONG).show();
                    switchTab(2);
                } else {
                    Toast.makeText(this, "❌ নম্বর পাওয়া যায়নি (Out of stock / API error)", Toast.LENGTH_LONG).show();
                }
            });
        }).start();
    }

    private void refreshPanelData() {
        new Thread(() -> {
            List<String> ranges = NumberPanel.fetchLiveRanges(getApplicationContext());
            List<NumberPanel.ConsoleHit> hits = NumberPanel.fetchConsoleHits(getApplicationContext());
            uiHandler.post(() -> {
                gridRanges.removeAllViews();
                for (String r : ranges) {
                    Button b = new Button(this);
                    b.setText(NumberPanel.CountryLookup.lookup(r) + "\n" + r);
                    b.setTextSize(11);
                    b.setTextColor(Color.WHITE);
                    b.setBackgroundColor(Color.parseColor(r.equals(NumberPanel.getSelectedRange(this)) ? "#006600" : "#222222"));
                    GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
                    lp.width = 0;
                    lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
                    lp.setMargins(4, 4, 4, 4);
                    b.setLayoutParams(lp);
                    b.setOnClickListener(v -> {
                        NumberPanel.setSelectedRange(this, r);
                        etManualRange.setText(r);
                        updateActiveRangeLabel();
                        Toast.makeText(this, "সিলেক্ট হয়েছে: " + r, Toast.LENGTH_SHORT).show();
                    });
                    gridRanges.addView(b);
                }

                listConsole.removeAllViews();
                for (NumberPanel.ConsoleHit h : hits) {
                    TextView tv = new TextView(this);
                    String otpTag = h.otpPreview.isEmpty() ? "" : " | OTP: " + h.otpPreview;
                    tv.setText(NumberPanel.CountryLookup.lookup(h.range) + " " + h.range + otpTag + "\n" + h.message);
                    tv.setTextColor(Color.parseColor("#DDDDDD"));
                    tv.setBackgroundColor(Color.parseColor("#1B1B1B"));
                    tv.setTextSize(11);
                    tv.setPadding(10, 8, 10, 8);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    lp.setMargins(0, 0, 0, 6);
                    tv.setLayoutParams(lp);
                    tv.setOnClickListener(v -> {
                        if (!h.range.isEmpty()) {
                            NumberPanel.setSelectedRange(this, h.range);
                            etManualRange.setText(h.range);
                            updateActiveRangeLabel();
                            Toast.makeText(this, "সিলেক্ট হয়েছে: " + h.range, Toast.LENGTH_SHORT).show();
                        }
                    });
                    listConsole.addView(tv);
                }
            });
        }).start();
    }

    private void renderSavedList() {
        if (currentTab != 2) return;
        List<NumberPanel.SavedNum> items = NumberPanel.loadSavedNumbers(this);
        listSavedOtp.removeAllViews();
        long now = System.currentTimeMillis();

        for (NumberPanel.SavedNum item : items) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setBackgroundColor(Color.parseColor("#1D1D1D"));
            row.setPadding(10, 8, 10, 8);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.setMargins(0, 0, 0, 8);
            row.setLayoutParams(rlp);

            String timer = "";
            if ("Monitoring".equals(item.otpStatus) && item.expireTime > now) {
                long remSec = (item.expireTime - now) / 1000L;
                timer = " (" + (remSec / 60) + "m " + (remSec % 60) + "s left)";
            }

            TextView info = new TextView(this);
            info.setText(NumberPanel.CountryLookup.lookup(item.number) + " +" + item.number + "\nStatus: " + item.otpStatus + timer);
            info.setTextColor(item.otpStatus.startsWith("OTP:") ? Color.parseColor("#00FF66") : Color.WHITE);
            info.setTextSize(12);
            row.addView(info);

            LinearLayout btns = new LinearLayout(this);
            btns.setOrientation(LinearLayout.HORIZONTAL);
            btns.addView(makeSmallBtn("NUM", "#0066CC", v -> {
                NumberPanel.copyToClipboard(this, "+" + item.number);
                Toast.makeText(this, "কপি হয়েছে: +" + item.number, Toast.LENGTH_SHORT).show();
            }));
            btns.addView(makeSmallBtn("OTP", "#008800", v -> {
                if (!item.otpCode.isEmpty()) {
                    NumberPanel.copyToClipboard(this, item.otpCode);
                    Toast.makeText(this, "OTP কপি হয়েছে: " + item.otpCode, Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "এখনো OTP আসেনি", Toast.LENGTH_SHORT).show();
                }
            }));
            btns.addView(makeSmallBtn("DEL", "#880000", v -> {
                NumberPanel.deleteSavedNumber(this, item.number);
                renderSavedList();
            }));
            row.addView(btns);
            listSavedOtp.addView(row);
        }
    }

    private Button makeSmallBtn(String label, String colorHex, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(10);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(Color.parseColor(colorHex));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 85, 1f);
        lp.setMargins(3, 4, 3, 0);
        b.setLayoutParams(lp);
        b.setOnClickListener(l);
        return b;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (AutoService.instance != null) {
            btnAccessibility.setText("1. Accessibility: ENABLED ✅");
            btnAccessibility.setBackgroundColor(Color.parseColor("#006600"));
        } else {
            btnAccessibility.setText("1. Grant Accessibility Permission");
            btnAccessibility.setBackgroundColor(Color.parseColor("#333333"));
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)) {
            btnOverlay.setText("2. Overlay: ENABLED ✅");
            btnOverlay.setBackgroundColor(Color.parseColor("#006600"));
        } else {
            btnOverlay.setText("2. Grant Overlay Permission");
            btnOverlay.setBackgroundColor(Color.parseColor("#333333"));
        }
        updateActiveRangeLabel();
        if (currentTab == 1) uiHandler.post(panelPoller);
        if (currentTab == 2) uiHandler.post(timerPoller);
    }

    @Override
    protected void onPause() {
        super.onPause();
        uiHandler.removeCallbacks(panelPoller);
        uiHandler.removeCallbacks(timerPoller);
    }

    // ═══════════════════════════════════════════════════════
    //   AUTO SERVICE - DIRECT TREE WALKER (NO MISSED SCREENS)
    // ═══════════════════════════════════════════════════════
    public static class AutoService extends AccessibilityService {

        public static AutoService instance = null;
        public static String targetPassword = "P@ssword2026!";
        public static String selectedGender = "Male";
        private static boolean isArmed = false;

        private static final String[] FIRST_NAMES = {"Sabbir", "Rahim", "Tanvir", "Karim", "Fahim", "Hasan", "Arif", "Shakib", "Nadim", "Mehedi", "Rahul", "Imran"};
        private static final String[] LAST_NAMES = {"Hossain", "Khan", "Ahmed", "Islam", "Rahman", "Chowdhury", "Mahmud", "Sarker", "Haque", "Sheikh"};

        private WindowManager windowManager;
        private Button btnFloating;
        private final Handler mainHandler = new Handler(Looper.getMainLooper());
        private final Random random = new Random();

        private boolean isBusy = false;
        private long busyStartTime = 0;
        private long nextAllowedTime = 0;
        private boolean genderClicked = false;
        private boolean passwordFilled = false;
        private boolean isFetchingNum = false;
        private String allocatedNumber = null;
        private int screenWidth = 1080;
        private int screenHeight = 2400;

        private static class NodeItem {
            AccessibilityNodeInfo node;
            String text, desc, hint;
            Rect rect;
            boolean isEdit, isPassword;
        }

        private final Runnable pollLoop = new Runnable() {
            @Override
            public void run() {
                if (isArmed) {
                    scanAndProcess();
                    mainHandler.postDelayed(this, 240);
                }
            }
        };

        @Override
        public void onServiceConnected() {
            super.onServiceConnected();
            instance = this;
            AccessibilityServiceInfo info = new AccessibilityServiceInfo();
            info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED | AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED;
            info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC;
            info.flags = AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS |
                         AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS |
                         AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
            info.notificationTimeout = 50;
            setServiceInfo(info);

            WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            if (wm != null) {
                DisplayMetrics dm = new DisplayMetrics();
                wm.getDefaultDisplay().getRealMetrics(dm);
                screenWidth = dm.widthPixels;
                screenHeight = dm.heightPixels;
            }
        }

        @Override public void onAccessibilityEvent(AccessibilityEvent event) {}

        private synchronized void scanAndProcess() {
            if (!isArmed) return;

            long now = System.currentTimeMillis();
            if (isBusy && (now - busyStartTime > 1200)) isBusy = false;
            if (isBusy || now < nextAllowedTime) return;

            AccessibilityNodeInfo root = getFacebookRoot();
            if (root == null) return;

            List<NodeItem> items = new ArrayList<>();
            StringBuilder allSb = new StringBuilder();

            try {
                collectTree(root, items, allSb);
                String screen = allSb.toString();

                // ১০. Terms & Conditions -> I agree
                if (screen.contains("i agree") || screen.contains("terms and policies")) {
                    showState("AGREE", Color.parseColor("#DD8800"));
                    NodeItem btn = findExactItem(items, "i agree", "sign up");
                    if (clickItem(btn)) {
                        stopArming();
                        showState("DONE! ✅", Color.parseColor("#00AA00"));
                        mainHandler.post(() -> Toast.makeText(AutoService.this, "🎉 ফর্ম পূরণ সম্পন্ন! OTP মনিটরিং চলছে...", Toast.LENGTH_LONG).show());
                    }
                    return;
                }

                // ৯. Password স্ক্রিন
                if (screen.contains("create a password") || screen.contains("remember login info") || screen.contains("password can't be empty") || screen.contains("new password")) {
                    genderClicked = false;
                    showState("PASS", Color.parseColor("#DD8800"));
                    NodeItem passField = findPasswordField(items);
                    if (passField != null) {
                        if (isItemEmpty(passField, "password") && !passwordFilled) {
                            if (focusAndType(passField, targetPassword)) passwordFilled = true;
                            nextAllowedTime = now + 500;
                            return;
                        }
                        NodeItem nextBtn = findExactItem(items, "next", "continue", "sign up");
                        if (clickItem(nextBtn)) nextAllowedTime = now + 850;
                    } else {
                        NodeItem hintNode = findExactItem(items, "password");
                        if (clickItem(hintNode)) nextAllowedTime = now + 450;
                    }
                    return;
                }

                // ৮. Mobile number স্ক্রিন -> প্যানেল থেকে রিয়েল নম্বর
                if (screen.contains("what's your mobile number") || screen.contains("sign up with email") || screen.contains("can be contacted")) {
                    genderClicked = false;
                    passwordFilled = false;
                    if (allocatedNumber == null) {
                        if (!isFetchingNum) {
                            isFetchingNum = true;
                            showState("GET#...", Color.parseColor("#0066CC"));
                            new Thread(() -> {
                                String digits = NumberPanel.getNumber(getApplicationContext(), NumberPanel.getSelectedRange(getApplicationContext()));
                                if (digits != null) {
                                    allocatedNumber = digits;
                                    NumberPanel.copyToClipboard(getApplicationContext(), "+" + digits);
                                    NumberPanel.addSavedNumber(getApplicationContext(), digits);
                                    NumberPanel.startOtpWatcher(getApplicationContext(), digits, null);
                                    showState("NUM OK", Color.parseColor("#008800"));
                                } else {
                                    showState("NO NUM", Color.parseColor("#AA0000"));
                                    mainHandler.post(() -> Toast.makeText(AutoService.this, "❌ প্যানেলে নম্বর নেই!", Toast.LENGTH_SHORT).show());
                                }
                                isFetchingNum = false;
                            }).start();
                        }
                        nextAllowedTime = now + 500;
                        return;
                    }

                    showState("NUM", Color.parseColor("#DD8800"));
                    NodeItem phoneField = findLastEdit(items, false);
                    if (phoneField != null) {
                        if (isItemEmpty(phoneField, "mobile number") || phoneField.text.length() < 6) {
                            focusAndType(phoneField, "+" + allocatedNumber);
                            nextAllowedTime = now + 500;
                            return;
                        }
                        NodeItem nextBtn = findExactItem(items, "next", "continue");
                        if (clickItem(nextBtn)) nextAllowedTime = now + 850;
                    } else {
                        NodeItem hintNode = findExactItem(items, "mobile number");
                        if (clickItem(hintNode)) nextAllowedTime = now + 450;
                    }
                    return;
                }

                // ৭. Gender স্ক্রিন
                if (screen.contains("what's your gender") || screen.contains("more options") || screen.contains("sees your gender")) {
                    passwordFilled = false;
                    showState("GEND", Color.parseColor("#DD8800"));
                    if (!genderClicked) {
                        NodeItem gBtn = findExactItem(items, selectedGender.toLowerCase(Locale.US));
                        if (clickItem(gBtn)) {
                            genderClicked = true;
                            nextAllowedTime = now + 500;
                        }
                    } else {
                        NodeItem nextBtn = findExactItem(items, "next", "continue");
                        if (clickItem(nextBtn)) nextAllowedTime = now + 850;
                    }
                    return;
                }

                // ৬. বয়স কনফার্মেশন পপআপ -> OK
                if (screen.contains("setting your birthday") || screen.contains("choose to share it")) {
                    showState("OK", Color.parseColor("#DD8800"));
                    NodeItem okBtn = findExactItem(items, "ok");
                    if (clickItem(okBtn)) nextAllowedTime = now + 850;
                    return;
                }

                // ৫. Age স্ক্রিন ("How old are you?")
                if (screen.contains("how old are you") || screen.contains("use date of birth")) {
                    genderClicked = false;
                    passwordFilled = false;
                    showState("AGE", Color.parseColor("#DD8800"));
                    NodeItem ageField = findLastEdit(items, false);
                    if (ageField != null) {
                        if (isItemEmpty(ageField, "age")) {
                            focusAndType(ageField, String.valueOf(20 + random.nextInt(6)));
                            nextAllowedTime = now + 500;
                            return;
                        }
                        NodeItem nextBtn = findExactItem(items, "next", "continue");
                        if (clickItem(nextBtn)) nextAllowedTime = now + 850;
                    } else {
                        NodeItem hintNode = findExactItem(items, "age");
                        if (clickItem(hintNode)) nextAllowedTime = now + 450;
                    }
                    return;
                }

                // ৪. Birthday স্ক্রিন -> ডাবল Next ক্লিক
                if (screen.contains("what's your birthday") || screen.contains("choose your date of birth") || screen.contains("real birthday")) {
                    genderClicked = false;
                    passwordFilled = false;
                    showState("BDAY", Color.parseColor("#DD8800"));
                    NodeItem nextBtn = findExactItem(items, "next", "continue");
                    if (clickItem(nextBtn)) nextAllowedTime = now + 650;
                    return;
                }

                // ৩. Name স্ক্রিন
                if (screen.contains("what's your name") || screen.contains("enter the name you use") || screen.contains("first name")) {
                    genderClicked = false;
                    passwordFilled = false;
                    allocatedNumber = null;
                    showState("NAME", Color.parseColor("#DD8800"));
                    List<NodeItem> textEdits = new ArrayList<>();
                    for (NodeItem it : items) if (it.isEdit && !it.isPassword) textEdits.add(it);
                    if (textEdits.size() >= 2) {
                        NodeItem fn = textEdits.get(textEdits.size() - 2);
                        NodeItem ln = textEdits.get(textEdits.size() - 1);
                        if (isItemEmpty(fn, "first name")) {
                            focusAndType(fn, FIRST_NAMES[random.nextInt(FIRST_NAMES.length)]);
                            nextAllowedTime = now + 450;
                            return;
                        }
                        if (isItemEmpty(ln, "last name")) {
                            focusAndType(ln, LAST_NAMES[random.nextInt(LAST_NAMES.length)]);
                            nextAllowedTime = now + 450;
                            return;
                        }
                        NodeItem nextBtn = findExactItem(items, "next", "continue");
                        if (clickItem(nextBtn)) nextAllowedTime = now + 850;
                    } else if (textEdits.size() == 1) {
                        if (isItemEmpty(textEdits.get(0), "first name")) {
                            focusAndType(textEdits.get(0), FIRST_NAMES[random.nextInt(FIRST_NAMES.length)]);
                            nextAllowedTime = now + 450;
                            return;
                        }
                        clickItem(findExactItem(items, "last name"));
                        nextAllowedTime = now + 450;
                    } else {
                        clickItem(findExactItem(items, "first name"));
                        nextAllowedTime = now + 450;
                    }
                    return;
                }

                // ২. Get started স্ক্রিন
                if (screen.contains("meta account") || screen.contains("get started on facebook") ||
                   (screen.contains("get started") && screen.contains("find my account"))) {
                    showState("START", Color.parseColor("#DD8800"));
                    NodeItem gsBtn = findExactItem(items, "get started");
                    if (!clickItem(gsBtn)) {
                        realTap(screenWidth / 2, (int) (screenHeight * 0.875));
                    }
                    nextAllowedTime = now + 900;
                    return;
                }

                // ১. Login স্ক্রিন
                if (screen.contains("create new account") || screen.contains("create new facebook account") || screen.contains("join facebook")) {
                    genderClicked = false;
                    passwordFilled = false;
                    allocatedNumber = null;
                    showState("NEW", Color.parseColor("#DD8800"));
                    NodeItem newBtn = findExactItem(items, "create new account", "create new facebook account", "join facebook");
                    if (clickItem(newBtn)) nextAllowedTime = now + 950;
                }

            } finally {
                for (NodeItem it : items) {
                    try { it.node.recycle(); } catch (Exception ignored) {}
                }
                root.recycle();
            }
        }

        // Litho ও Bloks সহ পুরো ট্রি একবারে স্ক্যান করে সব টেক্সট ও বাটন সংগ্রহ
        private void collectTree(AccessibilityNodeInfo node, List<NodeItem> items, StringBuilder allSb) {
            if (node == null) return;
            Rect r = new Rect();
            node.getBoundsInScreen(r);

            if (r.width() > 2 && r.height() > 2 && r.bottom > 0 && r.top < screenHeight && r.right > 0 && r.left < screenWidth) {
                String t = norm(node.getText());
                String d = norm(node.getContentDescription());
                String h = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ? norm(node.getHintText()) : "";
                String cls = node.getClassName() != null ? node.getClassName().toString().toLowerCase(Locale.US) : "";
                boolean isEdit = cls.contains("edittext") || node.isEditable();

                if (!t.isEmpty()) allSb.append(t).append(" | ");
                if (!d.isEmpty()) allSb.append(d).append(" | ");
                if (!h.isEmpty()) allSb.append(h).append(" | ");

                if (!t.isEmpty() || !d.isEmpty() || isEdit) {
                    NodeItem it = new NodeItem();
                    it.node = AccessibilityNodeInfo.obtain(node);
                    it.text = t;
                    it.desc = d;
                    it.hint = h;
                    it.rect = r;
                    it.isEdit = isEdit;
                    it.isPassword = node.isPassword();
                    items.add(it);
                }
            }

            int count = node.getChildCount();
            for (int i = 0; i < count; i++) {
                AccessibilityNodeInfo c = node.getChild(i);
                if (c != null) {
                    collectTree(c, items, allSb);
                    c.recycle();
                }
            }
        }

        private String norm(CharSequence cs) {
            if (cs == null) return "";
            return cs.toString().replace('\u2019', '\'').replace('\u2018', '\'').replace('\u00A0', ' ').trim().toLowerCase(Locale.US);
        }

        private NodeItem findExactItem(List<NodeItem> items, String... targets) {
            for (String target : targets) {
                for (int i = items.size() - 1; i >= 0; i--) {
                    NodeItem it = items.get(i);
                    if (it.text.equals(target) || it.desc.equals(target)) return it;
                }
                for (int i = items.size() - 1; i >= 0; i--) {
                    NodeItem it = items.get(i);
                    if ((it.text.contains(target) && it.text.length() < target.length() + 8) ||
                        (it.desc.contains(target) && it.desc.length() < target.length() + 8)) {
                        return it;
                    }
                }
            }
            return null;
        }

        private NodeItem findLastEdit(List<NodeItem> items, boolean wantPassword) {
            for (int i = items.size() - 1; i >= 0; i--) {
                NodeItem it = items.get(i);
                if (it.isEdit && it.isPassword == wantPassword) return it;
            }
            for (int i = items.size() - 1; i >= 0; i--) {
                if (items.get(i).isEdit) return items.get(i);
            }
            return null;
        }

        private NodeItem findPasswordField(List<NodeItem> items) {
            for (int i = items.size() - 1; i >= 0; i--) {
                NodeItem it = items.get(i);
                if (it.isEdit && (it.isPassword || it.hint.contains("password") || it.text.contains("password"))) return it;
            }
            return findLastEdit(items, true);
        }

        private boolean isItemEmpty(NodeItem it, String hint) {
            if (it == null) return true;
            String s = it.text;
            if (s.isEmpty() || s.equals(hint) || (!it.hint.isEmpty() && s.equals(it.hint))) return true;
            return false;
        }

        private boolean clickItem(NodeItem it) {
            if (it == null) return false;
            if (it.rect.width() > 5 && it.rect.height() > 5 && it.rect.top >= 0 && it.rect.bottom <= screenHeight) {
                if (realTap(it.rect.centerX(), it.rect.centerY())) return true;
            }
            if (it.node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
            AccessibilityNodeInfo p = it.node.getParent();
            if (p != null) {
                boolean ok = p.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                p.recycle();
                return ok;
            }
            return false;
        }

        private boolean focusAndType(NodeItem it, String value) {
            if (it == null) return false;
            it.node.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
            Bundle args = new Bundle();
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value);
            boolean setOk = it.node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
            it.node.refresh();
            String fresh = norm(it.node.getText());
            if (setOk && !fresh.isEmpty() && !fresh.equals(it.hint) && !fresh.equals("password") && !fresh.equals("age")) {
                return true;
            }

            if (!it.node.isFocused()) {
                realTap(it.rect.left + Math.min(it.rect.width() / 4, 120), it.rect.centerY());
                return false;
            }

            AccessibilityNodeInfo sysFocus = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            if (sysFocus != null) {
                boolean ok2 = sysFocus.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
                if (!ok2) ok2 = pasteToNode(sysFocus, value);
                sysFocus.recycle();
                if (ok2) return true;
            }
            return pasteToNode(it.node, value);
        }

        private boolean pasteToNode(AccessibilityNodeInfo node, String text) {
            try {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("fb", text));
                    return node.performAction(AccessibilityNodeInfo.ACTION_PASTE);
                }
            } catch (Exception ignored) {}
            return false;
        }

        private AccessibilityNodeInfo getFacebookRoot() {
            AccessibilityNodeInfo active = getRootInActiveWindow();
            if (active != null && active.getPackageName() != null &&
                active.getPackageName().toString().toLowerCase(Locale.US).contains("facebook")) return active;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                try {
                    List<AccessibilityWindowInfo> windows = getWindows();
                    if (windows != null) {
                        for (int i = windows.size() - 1; i >= 0; i--) {
                            AccessibilityWindowInfo w = windows.get(i);
                            if (w == null) continue;
                            AccessibilityNodeInfo r = w.getRoot();
                            if (r != null) {
                                if (r.getPackageName() != null && r.getPackageName().toString().toLowerCase(Locale.US).contains("facebook")) {
                                    if (active != null) active.recycle();
                                    return r;
                                }
                                r.recycle();
                            }
                        }
                    }
                } catch (Exception ignored) {}
            }
            return active;
        }

        private boolean realTap(int x, int y) {
            if (isBusy || Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false;
            isBusy = true;
            busyStartTime = System.currentTimeMillis();
            try {
                GestureDescription.Builder builder = new GestureDescription.Builder();
                Path path = new Path();
                path.moveTo(x, y);
                path.lineTo(x, y + 1);
                builder.addStroke(new GestureDescription.StrokeDescription(path, 0, 75));
                boolean ok = dispatchGesture(builder.build(), new GestureResultCallback() {
                    @Override public void onCompleted(GestureDescription g) { isBusy = false; }
                    @Override public void onCancelled(GestureDescription g) { isBusy = false; }
                }, null);
                if (!ok) isBusy = false;
                return ok;
            } catch (Exception e) { isBusy = false; }
            return false;
        }

        public void showFloatingButton() {
            if (btnFloating != null) return;
            windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);

            btnFloating = new Button(this);
            btnFloating.setText("START");
            btnFloating.setTextColor(Color.WHITE);
            btnFloating.setBackgroundColor(Color.parseColor("#008800"));
            btnFloating.setTextSize(11);
            btnFloating.setPadding(4, 4, 4, 4);

            int layoutType = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;

            final WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    165, 95, layoutType, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
            params.gravity = Gravity.TOP | Gravity.START;
            params.x = Math.max(20, screenWidth - 190);
            params.y = (int) (screenHeight * 0.72);

            btnFloating.setOnTouchListener(new View.OnTouchListener() {
                private int initialX, initialY;
                private float initialTouchX, initialTouchY;
                private boolean isMove = false;
                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    switch (event.getAction()) {
                        case MotionEvent.ACTION_DOWN:
                            initialX = params.x; initialY = params.y;
                            initialTouchX = event.getRawX(); initialTouchY = event.getRawY();
                            isMove = false; return true;
                        case MotionEvent.ACTION_MOVE:
                            int dx = (int) (event.getRawX() - initialTouchX);
                            int dy = (int) (event.getRawY() - initialTouchY);
                            if (Math.abs(dx) > 10 || Math.abs(dy) > 10) {
                                isMove = true; params.x = initialX + dx; params.y = initialY + dy;
                                windowManager.updateViewLayout(btnFloating, params);
                            }
                            return true;
                        case MotionEvent.ACTION_UP:
                            if (!isMove) toggleArm();
                            return true;
                    }
                    return false;
                }
            });
            windowManager.addView(btnFloating, params);
        }

        private void toggleArm() {
            if (!isArmed) {
                isArmed = true; isBusy = false; genderClicked = false; passwordFilled = false;
                isFetchingNum = false; allocatedNumber = null; nextAllowedTime = 0;
                showState("SCAN...", Color.parseColor("#DD8800"));
                mainHandler.removeCallbacks(pollLoop);
                mainHandler.post(pollLoop);
            } else {
                stopArming();
                showState("START", Color.parseColor("#008800"));
            }
        }

        private void stopArming() {
            isArmed = false; isBusy = false; isFetchingNum = false;
            mainHandler.removeCallbacks(pollLoop);
        }

        private void showState(final String text, final int color) {
            mainHandler.post(() -> {
                if (btnFloating != null) {
                    btnFloating.setText(text);
                    btnFloating.setBackgroundColor(color);
                }
            });
        }

        public void removeFloatingButton() {
            stopArming();
            if (windowManager != null && btnFloating != null) {
                windowManager.removeView(btnFloating);
                btnFloating = null;
            }
        }

        @Override public void onInterrupt() { stopArming(); }

        @Override
        public void onDestroy() {
            super.onDestroy();
            removeFloatingButton();
            instance = null;
        }
    }
}