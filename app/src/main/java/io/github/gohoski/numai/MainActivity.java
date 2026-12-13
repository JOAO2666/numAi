package io.github.gohoski.numai;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.ClipboardManager;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.method.LinkMovementMethod;
import android.text.style.URLSpan;
import android.util.Log;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.View.OnClickListener;
import android.view.ViewGroup;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ToggleButton;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import cc.nnproject.json.JSON;
import cc.nnproject.json.JSONArray;
import cc.nnproject.json.JSONObject;
import io.github.gohoski.numai.api.ApiCallback;
import io.github.gohoski.numai.api.ApiError;
import io.github.gohoski.numai.api.ApiResult;
import io.github.gohoski.numai.api.ApiService;
import io.github.gohoski.numai.data.BackupManager;
import io.github.gohoski.numai.data.ChatManager;
import io.github.gohoski.numai.data.ConfigManager;
import io.github.gohoski.numai.data.MessageManager;
import io.github.gohoski.numai.data.StatsManager;
import io.github.gohoski.numai.model.Chat;
import io.github.gohoski.numai.model.Message;
import io.github.gohoski.numai.model.ModelInfo;
import io.github.gohoski.numai.model.ProviderSnapshot;
import io.github.gohoski.numai.model.Role;
import io.github.gohoski.numai.search.SearchEngine;
import io.github.gohoski.numai.search.SearchManager;
import io.github.gohoski.numai.search.SearchResult;
import io.github.gohoski.numai.search.WebFetcher;
import io.github.gohoski.numai.ui.Loading;
import io.github.gohoski.numai.ui.MessageAdapter;
import io.github.gohoski.numai.ui.ModelPickerDialog;
import io.github.gohoski.numai.ui.StatsDialog;
import io.github.gohoski.numai.util.AttachmentQueue;
import io.github.gohoski.numai.util.OpenAiDelta;
import io.github.gohoski.numai.util.QuickPhotoHelper;
import io.github.gohoski.numai.util.SSLDisabler;
import io.github.gohoski.numai.util.SpeechHelper;
import io.github.gohoski.numai.util.WatchUiHelper;

public class MainActivity extends Activity {
    private static final int REQUEST_CODE_PICK_IMAGE = 1;
    private static final int REQUEST_CODE_VOICE_INPUT = 3;
    private static final int REQUEST_CODE_DRIVE_BACKUP = 4;
    private static final int REQUEST_CODE_DRIVE_RESTORE = 5;
    private static final int REQUEST_CODE_EXPORT_MD = 6;
    private static final int REQUEST_CODE_PHOTO_PERMISSION = 7;
    private static final int MAX_QUICK_PHOTOS = 30;

    private static final String[] STYLE_VALUES = new String[]{
            "normal", "concise", "technical", "explanatory"
    };

    private ApiService apiService;
    private ConfigManager config;
    private SpeechHelper speechHelper;

    private ListView msgList;
    private View helloLayout;
    private EditText input;
    private MessageAdapter adapter;
    private ImageButton sendBtn;
    private ImageButton micBtn;
    private ToggleButton thinkingToggle;
    private View sendingStatusBar;
    private ProgressBar progressBar;
    private TextView imgCount;
    private TextView sendingStatus;
    private TextView activeModelChip;
    private TextView quickNewChatBtn;
    private TextView quickMenuBtn;
    private FrameLayout quickPromptsWrapper;
    private boolean autoScroll = true;
    private boolean isGenerating = false;
    private boolean isThinkingState = false;
    private InputStream currentStream;
    private volatile boolean isCancelled = false;
    private volatile int currentGenerationId = 0;
    private String activeChatId;
    private String activeChatGenerationId;
    private final Handler generationHandler = new Handler();
    int UPDATE_DELAY_MS = 250;

    private View attachButtonBox;
    private ImageButton attachBtn;
    private FrameLayout previewWrapper;
    private LinearLayout previewContainer;
    private View quickPhotoTray;
    private TextView quickPhotoTitle;
    private TextView quickPhotoClear;
    private TextView quickPhotoGalleryBtn;
    private TextView quickPhotoCloseBtn;
    private FrameLayout quickPhotoBody;
    private FrameLayout quickPhotoStripWrapper;
    private LinearLayout quickPhotoStrip;
    private View quickPhotoStateBox;
    private TextView quickPhotoStateText;
    private Button quickPhotoAllowBtn;
    private Button quickPhotoOpenGalleryBtn;
    private final List<QuickPhotoHelper.PhotoItem> quickPhotoItems = new ArrayList<QuickPhotoHelper.PhotoItem>();
    private final List<View> quickPhotoTileViews = new ArrayList<View>();
    private volatile int quickPhotoLoadGen = 0;
    private boolean photoPermissionAutoRequested = false;

    private final AttachmentQueue attachmentQueue = new AttachmentQueue();
    private final Object bufferLock = new Object();
    private final StringBuilder thinkBuffer = new StringBuilder();
    private final StringBuilder contentBuffer = new StringBuilder();
    private long nextImageId = System.currentTimeMillis();
    private Chat pendingMarkdownExportChat;

    private static class StreamToolCall {
        String id = "";
        String name = "";
        StringBuilder arguments = new StringBuilder();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        SSLDisabler.disableSSLCertificateChecking();
        // Android versions before Froyo had unreliable HttpURLConnection
        // pooling. Modern devices benefit from connection reuse.
        if (Integer.parseInt(Build.VERSION.SDK) < 8) {
            System.setProperty("http.keepAlive", "false");
        }

        config = ConfigManager.getInstance(this);
        if (config.getConfig().getApiKey().length() == 0) {
            startActivity(new Intent(this, FirstTimeActivity.class));
            finish();
            return;
        }
        UPDATE_DELAY_MS = config.getConfig().getUpdateDelay();

        if (Integer.parseInt(Build.VERSION.SDK) >= 4) {
            speechHelper = new SpeechHelper(this);
        }

        if (savedInstanceState == null) {
            ChatManager.getInstance().loadChats(this);
        }

        apiService = new ApiService(this);
        msgList = (ListView) findViewById(R.id.messages_list);
        helloLayout = findViewById(R.id.hello_layout);
        input = (EditText) findViewById(R.id.message_input);
        sendBtn = (ImageButton) findViewById(R.id.send_button);
        attachButtonBox = findViewById(R.id.attach_button_box);
        attachBtn = (ImageButton) findViewById(R.id.attach_button);
        micBtn = (ImageButton) findViewById(R.id.mic_button);
        thinkingToggle = (ToggleButton) findViewById(R.id.thinking);
        activeModelChip = (TextView) findViewById(R.id.active_model_chip);
        quickNewChatBtn = (TextView) findViewById(R.id.quick_new_chat);
        quickMenuBtn = (TextView) findViewById(R.id.quick_menu_btn);
        quickPromptsWrapper = (FrameLayout) findViewById(R.id.quick_prompts_wrapper);

        quickPhotoTray = findViewById(R.id.quick_photo_tray);
        quickPhotoTitle = (TextView) findViewById(R.id.quick_photo_title);
        quickPhotoClear = (TextView) findViewById(R.id.quick_photo_clear);
        quickPhotoGalleryBtn = (TextView) findViewById(R.id.quick_photo_gallery_btn);
        quickPhotoCloseBtn = (TextView) findViewById(R.id.quick_photo_close_btn);
        quickPhotoBody = (FrameLayout) findViewById(R.id.quick_photo_body);
        quickPhotoStripWrapper = (FrameLayout) findViewById(R.id.quick_photo_strip_wrapper);
        quickPhotoStateBox = findViewById(R.id.quick_photo_state_box);
        quickPhotoStateText = (TextView) findViewById(R.id.quick_photo_state_text);
        quickPhotoAllowBtn = (Button) findViewById(R.id.quick_photo_allow_btn);
        quickPhotoOpenGalleryBtn = (Button) findViewById(R.id.quick_photo_open_gallery_btn);

        setupQuickHeaderBar();
        setupQuickPhotoTray();
        setupMiddleActionControls();
        setupQuickStarterPrompts();
        applyWatchModeUi();

        previewWrapper = (FrameLayout) findViewById(R.id.attachment_preview_wrapper);
        if (previewWrapper != null) {
            previewContainer = new LinearLayout(this);
            previewContainer.setOrientation(LinearLayout.HORIZONTAL);
            previewContainer.setGravity(Gravity.CENTER_VERTICAL);
            if (Integer.parseInt(Build.VERSION.SDK) >= 3) {
                android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(this);
                hsv.setLayoutParams(new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                hsv.setHorizontalScrollBarEnabled(false);
                hsv.addView(previewContainer, new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                previewWrapper.addView(hsv);
            } else {
                previewWrapper.addView(previewContainer, new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
        }
        sendingStatusBar = findViewById(R.id.sending_status_bar);
        progressBar = (ProgressBar) findViewById(R.id.waiting);
        sendingStatus = (TextView) findViewById(R.id.sending_status);
        imgCount = (TextView) findViewById(R.id.img_count);

        sendBtn.setOnClickListener(new OnClickListener() {
            public void onClick(View v) {
                closeQuickPhotoTray();
                if (attachmentQueue.isSendQueued()) {
                    cancelQueuedSend();
                } else if (isGenerating) {
                    stopGeneration();
                } else {
                    sendMessage();
                }
            }
        });

        attachBtn.setOnClickListener(new OnClickListener() {
            public void onClick(View view) {
                toggleQuickPhotoTray();
            }
        });
        attachBtn.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View view) {
                if (!attachmentQueue.hasAnyPendingOrReady()) return false;
                discardPendingImages();
                refreshQuickPhotoSelectionUi();
                Toast.makeText(MainActivity.this, R.string.attachments_cleared,
                        Toast.LENGTH_SHORT).show();
                return true;
            }
        });

        adapter = new MessageAdapter(this, MessageManager.getInstance().getMessages());
        msgList.setAdapter(adapter);
        scrollToBottom();
        updateEmptyState();
        resumeGenerationForCurrentChat();

        if (config.getConfig().getShrinkThink() && thinkingToggle != null) {
            LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) thinkingToggle.getLayoutParams();
            params.bottomMargin = (int) (3 * getResources().getDisplayMetrics().density + 0.5f);
            thinkingToggle.setLayoutParams(params);
        }

        msgList.setOnScrollListener(new AbsListView.OnScrollListener() {
            public void onScrollStateChanged(AbsListView view, int scrollState) {
                if (scrollState == SCROLL_STATE_TOUCH_SCROLL || scrollState == SCROLL_STATE_FLING) {
                    autoScroll = false;
                }
            }
            public void onScroll(AbsListView view, int firstVisibleItem, int visibleItemCount, int totalItemCount) {}
        });

        msgList.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> adapterView, View view, int position, long id) {
                if (position < 0 || position >= adapter.getCount()) return true;
                final Message selectedMsg = adapter.getItem(position);
                if (selectedMsg == null) return true;
                showMessageActionsDialog(selectedMsg);
                return true;
            }
        });
    }

    private void openSystemImagePicker() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        // Use the raw extra name so the app can keep its API 1 compatibility.
        // Android 4.3+ file pickers return multiple selections through ClipData.
        intent.putExtra("android.intent.extra.ALLOW_MULTIPLE", true);
        startActivityForResult(Intent.createChooser(intent, getString(R.string.select_picture)), REQUEST_CODE_PICK_IMAGE);
    }

    private void setupQuickHeaderBar() {
        updateHeaderChip();
        if (activeModelChip != null) {
            activeModelChip.setOnClickListener(new OnClickListener() {
                public void onClick(View v) {
                    showQuickModelPicker();
                }
            });
        }
        if (quickNewChatBtn != null) {
            quickNewChatBtn.setOnClickListener(new OnClickListener() {
                public void onClick(View v) {
                    ChatManager.getInstance().startNewChat();
                    refreshMessageAdapter();
                }
            });
        }
        if (quickMenuBtn != null) {
            quickMenuBtn.setOnClickListener(new OnClickListener() {
                public void onClick(View v) {
                    showQuickMenuDialog();
                }
            });
        }
    }

    private void updateHeaderChip() {
        if (activeModelChip == null || config == null) return;
        String chatModel = config.getConfig().getChatModel();
        if (chatModel == null || chatModel.trim().length() == 0) {
            activeModelChip.setText(R.string.no_model_selected);
        } else {
            activeModelChip.setText(chatModel);
        }
    }

    private void setupMiddleActionControls() {
        FrameLayout wrapper = (FrameLayout) findViewById(R.id.middle_controls_wrapper);
        LinearLayout container = (LinearLayout) findViewById(R.id.middle_controls_container);
        if (wrapper != null && container != null && Integer.parseInt(Build.VERSION.SDK) >= 3) {
            wrapper.removeView(container);
            android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(this);
            hsv.setHorizontalScrollBarEnabled(false);
            hsv.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.FILL_PARENT));
            hsv.addView(container, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.FILL_PARENT));
            wrapper.addView(hsv);
        }

        if (micBtn != null) {
            if (WatchUiHelper.isVoiceInputAvailable(this)) {
                micBtn.setImageResource(android.R.drawable.ic_btn_speak_now);
                micBtn.setVisibility(View.VISIBLE);
                micBtn.setOnClickListener(new OnClickListener() {
                    public void onClick(View v) {
                        try {
                            startActivityForResult(
                                    WatchUiHelper.createVoiceInputIntent(getString(R.string.ask_anything)),
                                    REQUEST_CODE_VOICE_INPUT);
                        } catch (Exception e) {
                            Toast.makeText(MainActivity.this, e.getMessage(), Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            } else {
                micBtn.setVisibility(View.GONE);
            }
        }
    }

    private void setupQuickStarterPrompts() {
        if (quickPromptsWrapper == null) return;
        quickPromptsWrapper.removeAllViews();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);

        final int[] labelIds = new int[]{
                R.string.quick_prompt_summarize,
                R.string.quick_prompt_explain,
                R.string.quick_prompt_translate,
                R.string.quick_prompt_photo
        };
        final int[] textIds = new int[]{
                R.string.quick_prompt_summarize_text,
                R.string.quick_prompt_explain_text,
                R.string.quick_prompt_translate_text,
                R.string.quick_prompt_photo_text
        };
        boolean watch = WatchUiHelper.isWatchMode(this, config.getWatchMode());
        int margin = WatchUiHelper.dp(this, 3);
        for (int i = 0; i < labelIds.length; i++) {
            final int promptRes = textIds[i];
            final boolean isPhotoPrompt = (labelIds[i] == R.string.quick_prompt_photo);
            Button chip = new Button(this);
            chip.setText(labelIds[i]);
            chip.setTextSize(watch ? 11f : 12f);
            int padH = WatchUiHelper.dp(this, watch ? 8 : 10);
            int padV = WatchUiHelper.dp(this, watch ? 4 : 6);
            chip.setPadding(padH, padV, padH, padV);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(margin, 0, margin, 0);
            chip.setOnClickListener(new OnClickListener() {
                public void onClick(View v) {
                    if (input != null) {
                        String prompt = getString(promptRes);
                        input.setText(prompt);
                        input.setSelection(prompt.length());
                        input.requestFocus();
                    }
                    if (isPhotoPrompt && !attachmentQueue.hasAnyPendingOrReady()) {
                        openQuickPhotoTray();
                    }
                }
            });
            row.addView(chip, lp);
        }

        if (Integer.parseInt(Build.VERSION.SDK) >= 3) {
            android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(this);
            hsv.setHorizontalScrollBarEnabled(false);
            hsv.addView(row, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            quickPromptsWrapper.addView(hsv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            quickPromptsWrapper.addView(row, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    private void applyWatchModeUi() {
        if (config == null) return;
        boolean watch = WatchUiHelper.isWatchMode(this, config.getWatchMode());

        View headerRow = findViewById(R.id.quick_header_row);
        if (headerRow != null) {
            ViewGroup.LayoutParams lp = headerRow.getLayoutParams();
            if (lp != null) {
                lp.height = WatchUiHelper.dp(this, watch ? 30 : 34);
                headerRow.setLayoutParams(lp);
            }
        }
        if (activeModelChip != null) {
            activeModelChip.setTextSize(watch ? 11f : 12f);
        }
        View actionRow = findViewById(R.id.action_bar_row);
        if (actionRow != null) {
            ViewGroup.LayoutParams lp = actionRow.getLayoutParams();
            if (lp != null) {
                lp.height = WatchUiHelper.dp(this, watch ? 48 : 52);
                actionRow.setLayoutParams(lp);
            }
        }
        if (attachButtonBox != null) {
            ViewGroup.LayoutParams lp = attachButtonBox.getLayoutParams();
            if (lp != null) {
                lp.width = WatchUiHelper.dp(this, watch ? 52 : 56);
                attachButtonBox.setLayoutParams(lp);
            }
        }
        if (sendBtn != null) {
            ViewGroup.LayoutParams lp = sendBtn.getLayoutParams();
            if (lp != null) {
                lp.width = WatchUiHelper.dp(this, watch ? 58 : 64);
                sendBtn.setLayoutParams(lp);
            }
        }
        if (thinkingToggle != null) {
            String label = getString(watch ? R.string.thinking_short : R.string.thinking);
            thinkingToggle.setTextOn(label);
            thinkingToggle.setTextOff(label);
            thinkingToggle.setChecked(thinkingToggle.isChecked());
            thinkingToggle.setTextSize(watch ? 11f : 13f);
            int padH = WatchUiHelper.dp(this, watch ? 6 : 8);
            thinkingToggle.setPadding(padH, 0, padH, 0);
        }
        if (quickPhotoBody != null) {
            ViewGroup.LayoutParams lp = quickPhotoBody.getLayoutParams();
            if (lp != null) {
                lp.height = WatchUiHelper.dp(this, watch ? 88 : 100);
                quickPhotoBody.setLayoutParams(lp);
            }
        }
        if (msgList != null) {
            int p = WatchUiHelper.dp(this, watch ? 3 : 6);
            msgList.setPadding(p, p, p, p);
        }
        if (input != null) {
            input.setMaxLines(watch ? 3 : 4);
            input.setTextSize(watch ? 13f : 14f);
        }
        ImageView bugdroid = (ImageView) findViewById(R.id.bugdroid);
        if (bugdroid != null) {
            int size = WatchUiHelper.dp(this, watch ? 56 : 96);
            ViewGroup.LayoutParams lp = bugdroid.getLayoutParams();
            if (lp != null) {
                lp.width = size;
                lp.height = size;
                bugdroid.setLayoutParams(lp);
            }
        }
        TextView helloTitle = (TextView) findViewById(R.id.hello_title);
        if (helloTitle != null) {
            helloTitle.setTextSize(watch ? 15f : 18f);
        }
    }

    private void showQuickMenuDialog() {
        String[] items = new String[]{
                getString(R.string.chats),
                getString(R.string.stats),
                getString(R.string.response_style_label),
                getString(R.string.drive_backup),
                getString(R.string.settings),
                getString(R.string.about),
                getString(R.string.exit)
        };
        new AlertDialog.Builder(this)
                .setItems(items, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        switch (which) {
                            case 0: showChatsDialog(); break;
                            case 1: StatsDialog.show(MainActivity.this); break;
                            case 2: showResponseStylePicker(); break;
                            case 3: showDriveBackupDialog(); break;
                            case 4:
                                startActivity(new Intent(MainActivity.this, SettingsActivity.class));
                                finish();
                                break;
                            case 5: showAboutDialog(); break;
                            case 6: exitApp(); break;
                        }
                    }
                })
                .show();
    }

    private void showResponseStylePicker() {
        String[] labels = new String[]{
                getString(R.string.response_style_normal),
                getString(R.string.response_style_concise),
                getString(R.string.response_style_technical),
                getString(R.string.response_style_explanatory)
        };
        int current = 0;
        String curStyle = config.getResponseStyle();
        for (int i = 0; i < STYLE_VALUES.length; i++) {
            if (STYLE_VALUES[i].equalsIgnoreCase(curStyle)) {
                current = i;
                break;
            }
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.response_style_label)
                .setSingleChoiceItems(labels, current, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        if (which >= 0 && which < STYLE_VALUES.length) {
                            config.updateResponseStyle(STYLE_VALUES[which]);
                        }
                        dialog.dismiss();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showQuickModelPicker() {
        List<ModelInfo> cached = config.getActiveProviderSettings().getCachedModels();
        if (cached != null && !cached.isEmpty()) {
            displayQuickModelPicker(cached);
            return;
        }
        final Loading loading = new Loading(this);
        apiService.getModelInfos(new ApiCallback<ArrayList<ModelInfo>>() {
            public void onSuccess(ArrayList<ModelInfo> models) {
                loading.dismiss();
                config.replaceModelCache(config.getActiveProviderId(), models);
                displayQuickModelPicker(models);
            }

            public void onError(ApiError error) {
                loading.dismiss();
                Toast.makeText(MainActivity.this, error.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void displayQuickModelPicker(List<ModelInfo> models) {
        ModelPickerDialog.show(this, getString(R.string.switch_model),
                models, config.getConfig().getChatModel(),
                new ModelPickerDialog.Callback() {
                    public void onModelSelected(ModelInfo model) {
                        config.updateChatModel(model.getId());
                        updateHeaderChip();
                    }

                    public void onRefreshRequested() {
                        config.invalidateModelCache(config.getActiveProviderId());
                        showQuickModelPicker();
                    }
                });
    }

    private void showDriveBackupDialog() {
        String[] options = new String[]{
                getString(R.string.save_to_drive),
                getString(R.string.restore_from_drive)
        };
        new AlertDialog.Builder(this)
                .setTitle(R.string.drive_backup)
                .setItems(options, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            String json = BackupManager.buildFullBackupJson(MainActivity.this);
                            if (!BackupManager.launchSaveToDrive(MainActivity.this,
                                    "numAi-backup.json", "application/json",
                                    REQUEST_CODE_DRIVE_BACKUP)) {
                                BackupManager.shareTextToDrive(MainActivity.this,
                                        getString(R.string.drive_backup), json);
                            }
                        } else if (which == 1) {
                            BackupManager.launchRestoreFromDrive(MainActivity.this,
                                    REQUEST_CODE_DRIVE_RESTORE);
                        }
                    }
                })
                .show();
    }

    private void showMessageActionsDialog(final Message selectedMsg) {
        final List<String> labels = new ArrayList<String>();
        final List<Integer> actions = new ArrayList<Integer>();

        labels.add(getString(android.R.string.copy));
        actions.add(Integer.valueOf(0));

        final String extractedCode = extractCodeBlocks(selectedMsg.getContent());
        if (extractedCode.length() > 0) {
            labels.add(getString(R.string.copy_code));
            actions.add(Integer.valueOf(1));
        }
        if (speechHelper != null && !selectedMsg.isSent()) {
            labels.add(getString(speechHelper.isSpeaking() ?
                    R.string.stop_speaking : R.string.speak_message));
            actions.add(Integer.valueOf(2));
        }
        if (selectedMsg.isSent()) {
            labels.add(getString(R.string.edit_resend));
            actions.add(Integer.valueOf(3));
        }
        labels.add(getString(R.string.regenerate));
        actions.add(Integer.valueOf(4));

        labels.add(getString(R.string.share_text));
        actions.add(Integer.valueOf(5));

        new AlertDialog.Builder(this)
                .setItems(labels.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which < 0 || which >= actions.size()) return;
                        int action = actions.get(which).intValue();
                        if (action == 0) {
                            ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                            clipboard.setText(selectedMsg.getContent());
                            Toast.makeText(MainActivity.this, R.string.text_copied, Toast.LENGTH_SHORT).show();
                        } else if (action == 1) {
                            ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                            clipboard.setText(extractedCode);
                            Toast.makeText(MainActivity.this, R.string.code_copied, Toast.LENGTH_SHORT).show();
                        } else if (action == 2 && speechHelper != null) {
                            if (speechHelper.isSpeaking()) {
                                speechHelper.stop();
                            } else if (!speechHelper.speak(selectedMsg.getContent())) {
                                Toast.makeText(MainActivity.this, R.string.tts_unavailable, Toast.LENGTH_SHORT).show();
                            }
                        } else if (action == 3) {
                            showEditAndResendDialog(selectedMsg);
                        } else if (action == 4) {
                            regenerateFromMessage(selectedMsg);
                        } else if (action == 5) {
                            BackupManager.shareTextToDrive(MainActivity.this,
                                    "numAi", selectedMsg.getContent());
                        }
                    }
                })
                .show();
    }

    private void showEditAndResendDialog(final Message selectedMsg) {
        final EditText editor = new EditText(this);
        editor.setText(selectedMsg.getContent());
        editor.setSingleLine(false);
        editor.setMaxLines(6);
        int pad = WatchUiHelper.dp(this, 10);
        editor.setPadding(pad, pad, pad, pad);

        new AlertDialog.Builder(this)
                .setTitle(R.string.edit_resend)
                .setView(editor)
                .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        String updated = editor.getText().toString().trim();
                        if (updated.length() == 0 && (selectedMsg.getInputImages() == null ||
                                selectedMsg.getInputImages().isEmpty())) {
                            return;
                        }
                        selectedMsg.setContent(updated);
                        selectedMsg.setError(false);
                        regenerateFromMessage(selectedMsg);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    static String extractCodeBlocks(String content) {
        if (content == null || content.indexOf("```") < 0) return "";
        StringBuilder sb = new StringBuilder();
        int pos = 0;
        while (pos < content.length()) {
            int start = content.indexOf("```", pos);
            if (start < 0) break;
            int lineBreak = content.indexOf('\n', start + 3);
            int codeStart = lineBreak >= 0 ? lineBreak + 1 : start + 3;
            int end = content.indexOf("```", codeStart);
            if (end < 0) break;
            if (sb.length() > 0) sb.append("\n\n");
            sb.append(content.substring(codeStart, end).trim());
            pos = end + 3;
        }
        return sb.toString();
    }

    private void regenerateFromMessage(final Message selectedMsg) {
        stopGeneration();

        List<Message> msgs = MessageManager.getInstance().getMessages();
        int index = msgs.indexOf(selectedMsg);
        if (index == -1) return;

        if (selectedMsg.isSent()) {
            while (msgs.size() > index + 1) {
                msgs.remove(msgs.size() - 1);
            }
        } else {
            while (msgs.size() > index) {
                msgs.remove(msgs.size() - 1);
            }
        }

        if (msgs.isEmpty()) return;

        autoScroll = true;
        currentStream = null;
        discardPendingImages();

        ChatManager.getInstance().onMessageAdded(this);
        refreshMessageAdapter();

        setSendButtonMode(true);
        input.setEnabled(false);
        attachBtn.setEnabled(false);
        setStatusBarState(true, null);

        requestAICompletion(thinkingToggle != null && thinkingToggle.isChecked());
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case R.id.chats:
                showChatsDialog();
                return true;
            case R.id.settings:
                startActivity(new Intent(this, SettingsActivity.class));
                finish();
                return true;
            case R.id.stats:
                StatsDialog.show(this);
                return true;
            case R.id.backup_drive:
                showDriveBackupDialog();
                return true;
            case R.id.exit:
                exitApp();
                return true;
            case R.id.about:
                showAboutDialog();
                return true;
            default:
                return super.onOptionsItemSelected(item);
        }
    }

    private void exitApp() {
        currentGenerationId++;
        isCancelled = true;
        if (currentStream != null) {
            try {
                currentStream.close();
            } catch (IOException ignored) {}
        }
        android.os.Process.killProcess(android.os.Process.myPid());
    }

    private void showAboutDialog() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(15, 15, 15, 15);

        final TextView app = new TextView(this);
        app.setText(getString(R.string.app_name) + " " + BuildConfig.VERSION_NAME);
        app.setTypeface(null, Typeface.BOLD);
        app.setTextSize(20);
        app.setGravity(Gravity.CENTER_HORIZONTAL);
        layout.addView(app);

        final ImageView imageView = new ImageView(this);
        imageView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        imageView.setImageResource(R.drawable.main_icon);
        layout.addView(imageView);

        final TextView text = new TextView(this);
        String ccLicense = getString(R.string.about_cc);
        SpannableStringBuilder sb = new SpannableStringBuilder(
                getString(R.string.about_, ccLicense) + "\n\nMIT License\n" +
                        "\n" +
                        "Copyright (c) 2021-2026 Arman Jussupgaliyev\n" +
                        "\n" +
                        "Permission is hereby granted, free of charge, to any person obtaining a copy\n" +
                        "of this software and associated documentation files (the \"Software\"), to deal\n" +
                        "in the Software without restriction, including without limitation the rights\n" +
                        "to use, copy, modify, merge, publish, distribute, sublicense, and/or sell\n" +
                        "copies of the Software, and to permit persons to whom the Software is\n" +
                        "furnished to do so, subject to the following conditions:\n" +
                        "\n" +
                        "The above copyright notice and this permission notice shall be included in all\n" +
                        "copies or substantial portions of the Software.\n" +
                        "\n" +
                        "THE SOFTWARE IS PROVIDED \"AS IS\", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR\n" +
                        "IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,\n" +
                        "FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE\n" +
                        "AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER\n" +
                        "LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,\n" +
                        "OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE\n" +
                        "SOFTWARE.");
        int linkStart = sb.toString().indexOf(ccLicense);
        if (linkStart >= 0)
            sb.setSpan(new URLSpan("https://creativecommons.org/licenses/by/3.0/"),
                    linkStart, linkStart + ccLicense.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setText(sb);
        text.setMovementMethod(LinkMovementMethod.getInstance());
        layout.addView(text);

        ScrollView scrollView = new ScrollView(this);
        scrollView.addView(layout);

        new AlertDialog.Builder(this)
                .setTitle(R.string.about)
                .setView(scrollView)
                .setNeutralButton(android.R.string.ok, null).show();
    }

    private void hideKeyboard() {
        if (Integer.parseInt(Build.VERSION.SDK) >= 3 && input != null) {
            try {
                Class<?> immClass = Class.forName("android.view.inputmethod.InputMethodManager");
                Object imm = getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) {
                    Method hideMethod = immClass.getMethod(
                            "hideSoftInputFromWindow",
                            android.os.IBinder.class,
                            Integer.TYPE
                    );
                    hideMethod.invoke(imm, input.getWindowToken(), 0);
                }
            } catch (Exception e) {
                Log.e("MainActivity", "Failed to hide soft keyboard", e);
            }
        }
    }

    private void showChatsDialog() {
        final List<Chat> sortedChats = ChatManager.getInstance().getSortedChats();
        List<String> optionsList = new ArrayList<String>();
        optionsList.add(getString(R.string.new_chat));
        for (int i = 0; i < sortedChats.size(); i++) {
            Chat c = sortedChats.get(i);
            String title = c.getTitle();
            if (title == null || title.length() == 0) title = "Chat";
            optionsList.add(title);
        }
        final String[] options = optionsList.toArray(new String[0]);

        new AlertDialog.Builder(this)
                .setTitle(R.string.chats)
                .setItems(options, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            ChatManager.getInstance().startNewChat();
                            refreshMessageAdapter();
                        } else {
                            final Chat selectedChat = sortedChats.get(which - 1);
                            showChatOptionsDialog(selectedChat);
                        }
                    }
                })
                .show();
    }

    private void showChatOptionsDialog(final Chat chat) {
        String[] actions = new String[]{
                getString(R.string.open),
                getString(R.string.rename),
                getString(R.string.export_markdown),
                getString(R.string.delete)
        };
        new AlertDialog.Builder(this)
                .setTitle(chat.getTitle())
                .setItems(actions, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            ChatManager.getInstance().setCurrentChat(MainActivity.this, chat);
                            refreshMessageAdapter();
                        } else if (which == 1) {
                            showRenameChatDialog(chat);
                        } else if (which == 2) {
                            exportChatToMarkdown(chat);
                        } else if (which == 3) {
                            confirmDeleteChat(chat);
                        }
                    }
                })
                .show();
    }

    private void showRenameChatDialog(final Chat chat) {
        final EditText editor = new EditText(this);
        editor.setSingleLine(true);
        editor.setText(chat.getTitle());
        int pad = WatchUiHelper.dp(this, 10);
        editor.setPadding(pad, pad, pad, pad);
        new AlertDialog.Builder(this)
                .setTitle(R.string.rename)
                .setView(editor)
                .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        ChatManager.getInstance().renameChat(
                                MainActivity.this, chat, editor.getText().toString());
                        Toast.makeText(MainActivity.this, R.string.chat_renamed, Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void exportChatToMarkdown(Chat chat) {
        ChatManager.getInstance().ensureMessagesLoaded(this, chat);
        pendingMarkdownExportChat = chat;
        String safeName = (chat.getTitle() == null || chat.getTitle().trim().length() == 0) ?
                "numAi-chat.md" : chat.getTitle().replaceAll("[^a-zA-Z0-9._-]", "_") + ".md";
        if (!BackupManager.launchSaveToDrive(this, safeName, "text/markdown", REQUEST_CODE_EXPORT_MD)) {
            String md = BackupManager.exportChatMarkdown(chat);
            BackupManager.shareTextToDrive(this, chat.getTitle(), md);
            pendingMarkdownExportChat = null;
        }
    }

    private void confirmDeleteChat(final Chat chat) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.delete_chat_title)
                .setMessage(getString(R.string.delete_chat_message, chat.getTitle()))
                .setPositiveButton(R.string.delete, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String generationId = ChatProcessingService.getActiveGenerationId(chat.getId());
                        if (generationId != null) {
                            ChatProcessingService.cancelGeneration(MainActivity.this,
                                    chat.getId(), generationId);
                            if (chat.getId().equals(activeChatId)) {
                                activeChatId = null;
                                activeChatGenerationId = null;
                            }
                        }
                        ChatManager.getInstance().deleteChat(MainActivity.this, chat);
                        refreshMessageAdapter();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void refreshMessageAdapter() {
        // Switching chats changes only the displayed adapter; other chat
        // generations remain owned by ChatProcessingService.
        isGenerating = false;
        isCancelled = false;
        activeChatId = null;
        activeChatGenerationId = null;
        autoScroll = true;
        closeQuickPhotoTray();
        discardPendingImages();
        resetUiIdleControls();
        adapter = new MessageAdapter(this, MessageManager.getInstance().getMessages());
        msgList.setAdapter(adapter);
        scrollToBottom();
        updateEmptyState();
        resumeGenerationForCurrentChat();
    }

    private void resumeGenerationForCurrentChat() {
        if (sendBtn == null || input == null || attachBtn == null || progressBar == null) return;
        Chat current = ChatManager.getInstance().getCurrentChat();
        if (current == null || current.getId() == null) return;
        if (activeChatGenerationId != null && current.getId().equals(activeChatId) &&
                ChatProcessingService.isGenerationActive(current.getId(), activeChatGenerationId)) {
            return;
        }

        String generationId = ChatProcessingService.getActiveGenerationId(current.getId());
        if (generationId == null) {
            if (current.getId().equals(activeChatId)) {
                activeChatId = null;
                activeChatGenerationId = null;
            }
            return;
        }

        activeChatId = current.getId();
        activeChatGenerationId = generationId;
        isGenerating = true;
        isCancelled = false;
        setSendButtonMode(true);
        input.setEnabled(false);
        attachBtn.setEnabled(false);
        setStatusBarState(true, null);
        observeGeneration(current, generationId);
    }

    private void updateEmptyState() {
        boolean hasMessages = adapter.getCount() > 0;
        helloLayout.setVisibility(hasMessages ? View.GONE : View.VISIBLE);
        msgList.setVisibility(hasMessages ? View.VISIBLE : View.GONE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (resultCode != RESULT_OK || data == null) return;

        if (requestCode == REQUEST_CODE_PICK_IMAGE) {
            boolean processedMultiple = processSelectedImages(data);
            if (!processedMultiple && data.getData() != null) {
                processSelectedImage(data.getData());
            }
        } else if (requestCode == REQUEST_CODE_VOICE_INPUT) {
            ArrayList<String> results = data.getStringArrayListExtra("android.speech.extra.RESULTS");
            if (results != null && !results.isEmpty() && input != null) {
                String spoken = results.get(0);
                if (spoken != null && spoken.trim().length() > 0) {
                    String current = input.getText().toString();
                    String combined = current.trim().length() == 0 ?
                            spoken.trim() : current + " " + spoken.trim();
                    input.setText(combined);
                    input.setSelection(combined.length());
                }
            }
        } else if (requestCode == REQUEST_CODE_DRIVE_BACKUP && data.getData() != null) {
            final Uri uri = data.getData();
            new Thread(new Runnable() {
                public void run() {
                    try {
                        String json = BackupManager.buildFullBackupJson(MainActivity.this);
                        BackupManager.writeTextToUri(MainActivity.this, uri, json);
                        runOnUiThread(new Runnable() {
                            public void run() {
                                Toast.makeText(MainActivity.this, R.string.backup_saved,
                                        Toast.LENGTH_SHORT).show();
                            }
                        });
                    } catch (final Exception e) {
                        runOnUiThread(new Runnable() {
                            public void run() {
                                Toast.makeText(MainActivity.this,
                                        getString(R.string.backup_failed, e.getMessage()),
                                        Toast.LENGTH_LONG).show();
                            }
                        });
                    }
                }
            }).start();
        } else if (requestCode == REQUEST_CODE_DRIVE_RESTORE && data.getData() != null) {
            final Uri uri = data.getData();
            new Thread(new Runnable() {
                public void run() {
                    try {
                        String raw = BackupManager.readTextFromUri(MainActivity.this, uri);
                        final int count = BackupManager.restoreFullBackupJson(MainActivity.this, raw);
                        runOnUiThread(new Runnable() {
                            public void run() {
                                Toast.makeText(MainActivity.this,
                                        getString(R.string.backup_restored, count),
                                        Toast.LENGTH_LONG).show();
                                applyWatchModeUi();
                                updateHeaderChip();
                                refreshMessageAdapter();
                            }
                        });
                    } catch (final Exception e) {
                        runOnUiThread(new Runnable() {
                            public void run() {
                                Toast.makeText(MainActivity.this,
                                        getString(R.string.backup_restore_failed, e.getMessage()),
                                        Toast.LENGTH_LONG).show();
                            }
                        });
                    }
                }
            }).start();
        } else if (requestCode == REQUEST_CODE_EXPORT_MD && data.getData() != null) {
            final Uri uri = data.getData();
            final Chat target = pendingMarkdownExportChat;
            pendingMarkdownExportChat = null;
            if (target != null) {
                new Thread(new Runnable() {
                    public void run() {
                        try {
                            String md = BackupManager.exportChatMarkdown(target);
                            BackupManager.writeTextToUri(MainActivity.this, uri, md);
                            runOnUiThread(new Runnable() {
                                public void run() {
                                    Toast.makeText(MainActivity.this, R.string.markdown_saved,
                                            Toast.LENGTH_SHORT).show();
                                }
                            });
                        } catch (final Exception e) {
                            runOnUiThread(new Runnable() {
                                public void run() {
                                    Toast.makeText(MainActivity.this,
                                            getString(R.string.backup_failed, e.getMessage()),
                                            Toast.LENGTH_LONG).show();
                                }
                            });
                        }
                    }
                }).start();
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (config != null) {
            updateHeaderChip();
            applyWatchModeUi();
        }
        resumeGenerationForCurrentChat();
    }

    @Override
    protected void onDestroy() {
        generationHandler.removeCallbacksAndMessages(null);
        closeQuickPhotoTray();
        discardPendingImages();
        if (speechHelper != null) {
            speechHelper.shutdown();
            speechHelper = null;
        }
        super.onDestroy();
    }

    private void discardPendingImages() {
        List<String> files = attachmentQueue.clearAll();
        for (int i = 0; i < files.size(); i++) {
            String fileName = files.get(i);
            if (fileName != null && !fileName.startsWith("data:image")) {
                deleteFile(fileName);
            }
        }
        if (previewContainer != null) {
            for (int i = 0; i < previewContainer.getChildCount(); i++) {
                View child = previewContainer.getChildAt(i);
                if (child != null) {
                    View box = child.findViewById(R.id.preview_thumb_box);
                    if (box != null) box.clearAnimation();
                    ImageView iv = (ImageView) child.findViewById(R.id.preview_image);
                    if (iv != null) {
                        iv.clearAnimation();
                        iv.setImageDrawable(null);
                    }
                }
            }
            previewContainer.removeAllViews();
        }
        if (previewWrapper != null) {
            previewWrapper.setVisibility(View.GONE);
        }
        if (imgCount != null) {
            imgCount.setText("0");
            imgCount.setVisibility(View.GONE);
        }
        refreshQuickPhotoSelectionUi();
    }

    private void removeAttachment(View previewItem, AttachmentQueue.Slot slot) {
        if (slot != null) {
            attachmentQueue.cancelSlot(slot);
            if (slot.fileName != null) {
                deleteFile(slot.fileName);
            }
        }
        if (previewItem != null && previewContainer != null) {
            View box = previewItem.findViewById(R.id.preview_thumb_box);
            if (box != null) box.clearAnimation();
            ImageView iv = (ImageView) previewItem.findViewById(R.id.preview_image);
            if (iv != null) {
                iv.clearAnimation();
                iv.setImageDrawable(null);
            }
            previewContainer.removeView(previewItem);
            if (previewContainer.getChildCount() == 0 && previewWrapper != null) {
                previewWrapper.setVisibility(View.GONE);
            }
        }
        updateImageCountBadge();
        refreshQuickPhotoSelectionUi();
        maybeFlushQueuedSend();
    }

    private void updateImageCountBadge() {
        if (imgCount == null) return;
        int totalCount = attachmentQueue.getTotalActiveCount();
        if (totalCount <= 0) {
            imgCount.setText("0");
            imgCount.setVisibility(View.GONE);
        } else {
            imgCount.setText(String.valueOf(totalCount));
            imgCount.setVisibility(View.VISIBLE);
        }
    }

    private void showImagePreviewDialog(String fileName) {
        Bitmap bitmap = decodeSampledBitmapFromFile(this, fileName, 1200, 1200);
        if (bitmap == null) return;
        ImageView view = new ImageView(this);
        view.setImageBitmap(bitmap);
        view.setAdjustViewBounds(true);
        new AlertDialog.Builder(this)
                .setTitle(R.string.preview_attachment)
                .setView(view)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    public static Bitmap decodeSampledBitmapFromFile(Context ctx, String fileName, int reqW, int reqH) {
        FileInputStream fis = null;
        try {
            fis = ctx.openFileInput(fileName);
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeStream(fis, null, options);
            fis.close();
            fis = null;

            options.inSampleSize = calculateInSampleSize(options, reqW, reqH);
            options.inJustDecodeBounds = false;

            fis = ctx.openFileInput(fileName);
            Bitmap bmp = BitmapFactory.decodeStream(fis, null, options);
            fis.close();
            fis = null;
            return bmp;
        } catch (Exception e) {
            return null;
        } catch (OutOfMemoryError oom) {
            return null;
        } finally {
            if (fis != null) {
                try { fis.close(); } catch (IOException ignored) {}
            }
        }
    }

    private boolean processSelectedImages(Intent data) {
        try {
            Method getClipData = data.getClass().getMethod("getClipData", new Class[0]);
            Object clipData = getClipData.invoke(data, new Object[0]);
            if (clipData == null) return false;

            Method getItemCount = clipData.getClass().getMethod("getItemCount", new Class[0]);
            Method getItemAt = clipData.getClass().getMethod("getItemAt", new Class[]{Integer.TYPE});
            int itemCount = ((Integer) getItemCount.invoke(clipData, new Object[0])).intValue();

            for (int i = 0; i < itemCount; i++) {
                Object item = getItemAt.invoke(clipData, new Object[]{Integer.valueOf(i)});
                Method getUri = item.getClass().getMethod("getUri", new Class[0]);
                Uri uri = (Uri) getUri.invoke(item, new Object[0]);
                if (uri != null) processSelectedImage(uri);
            }
            return itemCount > 0;
        } catch (Exception ignored) {
            // ClipData does not exist on old Android versions. The single-image
            // data URI fallback in onActivityResult keeps the old behavior working.
            return false;
        }
    }

    private void processSelectedImage(final Uri uri) {
        processSelectedImage(uri, uri == null ? null : uri.toString());
    }

    private void processSelectedImage(final Uri uri, final String sourceKey) {
        if (uri == null) return;
        final String fileName = "img_" + (nextImageId++) + ".jpg";
        final AttachmentQueue.Slot slot = attachmentQueue.beginLoading(fileName, sourceKey);
        updateImageCountBadge();

        final View previewItem;
        final View thumbBox;
        if (previewContainer != null) {
            previewItem = getLayoutInflater().inflate(R.layout.item_attachment_preview, previewContainer, false);
            previewItem.setTag(slot);
            thumbBox = previewItem.findViewById(R.id.preview_thumb_box);
            final ImageView previewImage = (ImageView) previewItem.findViewById(R.id.preview_image);
            final ProgressBar previewLoading = (ProgressBar) previewItem.findViewById(R.id.preview_loading);
            final TextView previewSize = (TextView) previewItem.findViewById(R.id.preview_size);
            final View previewRemove = previewItem.findViewById(R.id.preview_remove);

            previewLoading.setVisibility(View.VISIBLE);
            previewImage.setVisibility(View.INVISIBLE);
            if (previewSize != null) {
                previewSize.setText("…");
                previewSize.setVisibility(View.VISIBLE);
            }

            // Lightweight pulsing animation while compressing on smartwatch
            Animation pulse = new AlphaAnimation(0.45f, 1.0f);
            pulse.setDuration(550);
            pulse.setRepeatMode(Animation.REVERSE);
            pulse.setRepeatCount(Animation.INFINITE);
            if (thumbBox != null) {
                thumbBox.startAnimation(pulse);
            } else {
                previewItem.startAnimation(pulse);
            }

            previewRemove.setOnClickListener(new OnClickListener() {
                public void onClick(View v) {
                    removeAttachment(previewItem, slot);
                }
            });

            previewContainer.addView(previewItem);
            if (previewWrapper != null && (quickPhotoTray == null ||
                    quickPhotoTray.getVisibility() != View.VISIBLE)) {
                previewWrapper.setVisibility(View.VISIBLE);
            }
        } else {
            previewItem = null;
            thumbBox = null;
        }

        if (attachmentQueue.isSendQueued()) {
            setStatusBarState(true, getString(R.string.queued_sending_images,
                    attachmentQueue.getLoadingCount()));
        }

        new Thread(new Runnable() {
            public void run() {
                FileOutputStream fos = null;
                boolean success = false;
                Bitmap thumbBitmap = null;
                try {
                    Bitmap bitmap = null;
                    try {
                        bitmap = decodeSampledBitmap(MainActivity.this, uri, 1080, 1080, false);
                    } catch (OutOfMemoryError oom) {
                        System.gc();
                        bitmap = decodeSampledBitmap(MainActivity.this, uri, 720, 720, true);
                    }
                    if (bitmap != null && !slot.cancelled) {
                        fos = openFileOutput(fileName, Context.MODE_PRIVATE);
                        success = bitmap.compress(Bitmap.CompressFormat.JPEG, 75, fos);

                        if (success && !slot.cancelled) {
                            int w = bitmap.getWidth();
                            int h = bitmap.getHeight();
                            int maxDim = 128;
                            int targetW = maxDim;
                            int targetH = maxDim;
                            if (w > 0 && h > 0) {
                                if (w > h) {
                                    targetW = maxDim;
                                    targetH = Math.max(1, (h * maxDim) / w);
                                } else {
                                    targetH = maxDim;
                                    targetW = Math.max(1, (w * maxDim) / h);
                                }
                            }
                            thumbBitmap = Bitmap.createScaledBitmap(bitmap, targetW, targetH, true);
                        }
                        bitmap.recycle();
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                    success = false;
                } catch (OutOfMemoryError oom) {
                    success = false;
                } finally {
                    if (fos != null) {
                        try { fos.close(); } catch (IOException ignored) {}
                    }
                }

                final boolean finalSuccess = success;
                final Bitmap finalThumb = thumbBitmap;
                final long fileSize = success ? getFileStreamPath(fileName).length() : 0;
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (thumbBox != null) thumbBox.clearAnimation();
                        if (previewItem != null) previewItem.clearAnimation();

                        if (isFinishing() || slot.cancelled) {
                            deleteFile(fileName);
                            if (finalThumb != null) finalThumb.recycle();
                            maybeFlushQueuedSend();
                            return;
                        }

                        if (finalSuccess && finalThumb != null) {
                            attachmentQueue.markReady(slot);
                            updateImageCountBadge();
                            if (previewItem != null) {
                                ImageView previewImage = (ImageView) previewItem.findViewById(R.id.preview_image);
                                ProgressBar previewLoading = (ProgressBar) previewItem.findViewById(R.id.preview_loading);
                                TextView previewSize = (TextView) previewItem.findViewById(R.id.preview_size);
                                if (previewLoading != null) previewLoading.setVisibility(View.GONE);
                                if (previewImage != null) {
                                    previewImage.setVisibility(View.VISIBLE);
                                    previewImage.setImageBitmap(finalThumb);
                                    Animation fadeIn = new AlphaAnimation(0.0f, 1.0f);
                                    fadeIn.setDuration(180);
                                    previewImage.startAnimation(fadeIn);
                                    previewImage.setOnClickListener(new OnClickListener() {
                                        public void onClick(View v) {
                                            showImagePreviewDialog(fileName);
                                        }
                                    });
                                }
                                if (previewSize != null && fileSize > 0) {
                                    long kb = (fileSize + 1023) / 1024;
                                    previewSize.setText(kb + " KB");
                                    previewSize.setVisibility(View.VISIBLE);
                                }
                            }
                        } else {
                            attachmentQueue.markFailed(slot);
                            updateImageCountBadge();
                            deleteFile(fileName);
                            if (finalThumb != null) finalThumb.recycle();
                            if (previewItem != null && previewContainer != null) {
                                previewContainer.removeView(previewItem);
                                if (previewContainer.getChildCount() == 0 && previewWrapper != null) {
                                    previewWrapper.setVisibility(View.GONE);
                                }
                            }
                            Toast.makeText(MainActivity.this, R.string.space_fail, Toast.LENGTH_SHORT).show();
                        }
                        refreshQuickPhotoSelectionUi();
                        maybeFlushQueuedSend();
                    }
                });
            }
        }).start();
    }

    private void scrollToBottom() {
        if (!autoScroll) return;
        msgList.post(new Runnable() {
            public void run() {
                int count = adapter.getCount();
                if (count > 0) msgList.setSelection(count - 1);
            }
        });
    }

    private void stopGeneration() {
        final Chat current = ChatManager.getInstance().getCurrentChat();
        if (activeChatId != null && activeChatGenerationId != null &&
                activeChatId.equals(current.getId())) {
            ChatProcessingService.cancelGeneration(this, activeChatId,
                    activeChatGenerationId);
            List<Message> currentMessages = current.getMessages();
            for (int i = currentMessages.size() - 1; i >= 0; i--) {
                if (activeChatGenerationId.equals(
                        currentMessages.get(i).getGenerationId())) {
                    currentMessages.remove(i);
                }
            }
            ChatManager.getInstance().onMessageAdded(this, current);
            activeChatId = null;
            activeChatGenerationId = null;
            resetUIState();
            adapter.notifyDataSetChanged();
            updateEmptyState();
            return;
        }

        currentGenerationId++;
        isCancelled = true;
        if (currentStream != null) {
            try {
                currentStream.close();
            } catch (IOException ignored) {}
            currentStream = null;
        }

        List<Message> msgs = MessageManager.getInstance().getMessages();
        int size = msgs.size();
        if (size > 0 && msgs.get(size - 1).getRole().equals(Role.ASSISTANT.toString())) {
            Message lastMsg = msgs.get(size - 1);
            if ((lastMsg.getContent() == null || lastMsg.getContent().length() == 0) &&
                    (lastMsg.getToolCalls() == null || lastMsg.getToolCalls().size() == 0)) {
                msgs.remove(size - 1);
            }
        }
        resetUIState();
        ChatManager.getInstance().onMessageAdded(this, current);

        runOnUiThread(new Runnable() {
            public void run() {
                adapter.notifyDataSetChanged();
                updateEmptyState();
            }
        });
    }

    private void cancelQueuedSend() {
        AttachmentQueue.QueuedSend draft = attachmentQueue.cancelQueuedSend();
        if (draft != null && input != null) {
            input.setText(draft.text);
            input.setSelection(draft.text.length());
        }
        resetUiIdleControls();
        Toast.makeText(this, R.string.queued_send_cancelled, Toast.LENGTH_SHORT).show();
    }

    private void maybeFlushQueuedSend() {
        if (!attachmentQueue.isSendQueued()) return;
        int remaining = attachmentQueue.getLoadingCount();
        if (remaining > 0) {
            setStatusBarState(true, getString(R.string.queued_sending_images, remaining));
            return;
        }
        AttachmentQueue.QueuedSend pending = attachmentQueue.pollReadyToDispatch();
        if (pending == null) return;
        if (pending.text.length() == 0 && attachmentQueue.getReadyCount() == 0) {
            resetUiIdleControls();
            Toast.makeText(this, R.string.space_fail, Toast.LENGTH_SHORT).show();
            return;
        }
        dispatchPreparedMessage(pending.text, pending.thinking);
    }

    private void sendMessage() {
        closeQuickPhotoTray();
        String text = input.getText().toString().trim();
        final boolean thinking = thinkingToggle != null && thinkingToggle.isChecked();

        // Claude-style async queue: allow sending while photos are still attaching
        if (attachmentQueue.getLoadingCount() > 0) {
            attachmentQueue.armQueuedSend(text, thinking);
            hideKeyboard();
            input.setEnabled(false);
            setSendButtonMode(true);
            setStatusBarState(true, getString(R.string.queued_sending_images,
                    attachmentQueue.getLoadingCount()));
            return;
        }

        if (text.length() == 0 && attachmentQueue.getReadyCount() == 0) return;
        dispatchPreparedMessage(text, thinking);
    }

    private void dispatchPreparedMessage(String text, boolean thinking) {
        closeQuickPhotoTray();
        if (isGenerating) {
            stopGeneration();
        }
        hideKeyboard();
        autoScroll = true;
        currentStream = null;
        final List<String> selectedImages = attachmentQueue.consumeReadyFiles();
        Message userMessage = new Message(Role.USER, text, selectedImages, null);
        MessageManager.getInstance().addMessage(userMessage);
        ChatManager.getInstance().onMessageAdded(this);
        input.setText("");
        setSendButtonMode(true);
        input.setEnabled(false);
        attachBtn.setEnabled(false);
        setStatusBarState(true, getString(selectedImages.isEmpty() ?
                R.string.sending_message : R.string.sending_images));
        updateImageCountBadge();
        if (previewContainer != null) {
            previewContainer.removeAllViews();
        }
        if (previewWrapper != null) {
            previewWrapper.setVisibility(View.GONE);
        }
        adapter.notifyDataSetChanged();
        updateEmptyState();
        scrollToBottom();
        requestAICompletion(thinking);
    }

    private void requestAICompletion(boolean thinkingEnabled) {
        isGenerating = true;
        isCancelled = false;
        final Chat targetChat = ChatManager.getInstance().getCurrentChat();
        final List<Message> messages = targetChat.getMessages();
        if (messages.isEmpty()) {
            resetUIState();
            return;
        }
        final Message userMessage = messages.get(messages.size() - 1);
        activeChatId = targetChat.getId();
        activeChatGenerationId = UUID.randomUUID().toString();
        userMessage.setChatId(activeChatId);
        userMessage.setGenerationId(activeChatGenerationId);
        ChatManager.getInstance().onMessageAdded(this, targetChat);
        final ProviderSnapshot snapshot = config.createSnapshot();
        startChatProcessingService(ChatProcessingService.createIntent(this, targetChat,
                userMessage, snapshot, thinkingEnabled, activeChatGenerationId));
        observeGeneration(targetChat, activeChatGenerationId);
    }

    private void startChatProcessingService(Intent intent) {
        try {
            if (Integer.parseInt(Build.VERSION.SDK) >= 26) {
                Method method = Context.class.getMethod("startForegroundService", Intent.class);
                method.invoke(this, intent);
            } else {
                startService(intent);
            }
        } catch (Exception e) {
            startService(intent);
        }
    }

    private void observeGeneration(final Chat targetChat, final String generationId) {
        generationHandler.postDelayed(new Runnable() {
            public void run() {
                boolean active = ChatProcessingService.isGenerationActive(
                        targetChat.getId(), generationId);
                if (ChatManager.getInstance().getCurrentChat() == targetChat) {
                    adapter.notifyDataSetChanged();
                    updateEmptyState();
                    if (autoScroll) scrollToBottom();

                    if (sendingStatus != null && sendingStatus.getVisibility() == View.VISIBLE) {
                        List<Message> msgs = targetChat.getMessages();
                        if (msgs != null && !msgs.isEmpty()) {
                            Message last = msgs.get(msgs.size() - 1);
                            if (last != null && last.getRoleEnum() == Role.ASSISTANT) {
                                String content = last.getContent();
                                String think = last.getThinkingRaw();
                                if ((content != null && content.length() > 0) ||
                                        (think != null && think.length() > 0) ||
                                        last.getToolCalls() != null ||
                                        last.getOutputImage() != null) {
                                    sendingStatus.setVisibility(View.GONE);
                                }
                            }
                        }
                    }
                }
                if (active) {
                    generationHandler.postDelayed(this, UPDATE_DELAY_MS);
                } else if (ChatManager.getInstance().getCurrentChat() == targetChat) {
                    if (generationId.equals(activeChatGenerationId)) {
                        activeChatGenerationId = null;
                        activeChatId = null;
                        resetUIState();
                    }
                }
            }
        }, UPDATE_DELAY_MS);
    }

    public boolean isMessageSending(Message message) {
        if (message == null) return false;
        if (!isGenerating) return false;
        String chatId = message.getChatId();
        String genId = message.getGenerationId();
        if (chatId != null && genId != null) {
            if (ChatProcessingService.isGenerationActive(chatId, genId)) {
                return true;
            }
        }
        Chat current = ChatManager.getInstance().getCurrentChat();
        if (current != null && current.getMessages() != null) {
            List<Message> list = current.getMessages();
            for (int i = list.size() - 1; i >= 0; i--) {
                Message m = list.get(i);
                if (m.isSent()) {
                    return m == message;
                }
            }
        }
        return false;
    }

    private void setSendButtonMode(boolean stopMode) {
        if (sendBtn == null) return;
        sendBtn.setImageResource(stopMode ? R.drawable.ic_action_stop : android.R.drawable.ic_menu_send);
        sendBtn.setBackgroundResource(stopMode ? R.drawable.watch_stop_btn_bg : R.drawable.watch_send_btn_bg);
        sendBtn.setContentDescription(getString(stopMode ? R.string.stop_generation : R.string.send_message));
    }

    private void setStatusBarState(boolean showProgress, String statusText) {
        if (progressBar != null) {
            progressBar.setVisibility(showProgress ? View.VISIBLE : View.GONE);
        }
        boolean hasText = statusText != null && statusText.length() > 0;
        if (sendingStatus != null) {
            sendingStatus.setText(hasText ? statusText : "");
            sendingStatus.setVisibility(hasText ? View.VISIBLE : View.GONE);
        }
        if (sendingStatusBar != null) {
            sendingStatusBar.setVisibility((showProgress || hasText) ? View.VISIBLE : View.GONE);
        }
    }

    private void setupQuickPhotoTray() {
        if (quickPhotoStripWrapper != null) {
            quickPhotoStrip = new LinearLayout(this);
            quickPhotoStrip.setOrientation(LinearLayout.HORIZONTAL);
            quickPhotoStrip.setGravity(Gravity.CENTER_VERTICAL);
            if (Integer.parseInt(Build.VERSION.SDK) >= 3) {
                android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(this);
                hsv.setLayoutParams(new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.FILL_PARENT));
                hsv.setHorizontalScrollBarEnabled(false);
                hsv.addView(quickPhotoStrip, new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.FILL_PARENT));
                quickPhotoStripWrapper.addView(hsv);
            } else {
                quickPhotoStripWrapper.addView(quickPhotoStrip, new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.FILL_PARENT));
            }
        }
        if (quickPhotoCloseBtn != null) {
            quickPhotoCloseBtn.setOnClickListener(new OnClickListener() {
                public void onClick(View v) {
                    closeQuickPhotoTray();
                }
            });
        }
        if (quickPhotoGalleryBtn != null) {
            quickPhotoGalleryBtn.setOnClickListener(new OnClickListener() {
                public void onClick(View v) {
                    closeQuickPhotoTray();
                    openSystemImagePicker();
                }
            });
        }
        if (quickPhotoOpenGalleryBtn != null) {
            quickPhotoOpenGalleryBtn.setOnClickListener(new OnClickListener() {
                public void onClick(View v) {
                    closeQuickPhotoTray();
                    openSystemImagePicker();
                }
            });
        }
        if (quickPhotoClear != null) {
            quickPhotoClear.setOnClickListener(new OnClickListener() {
                public void onClick(View v) {
                    discardPendingImages();
                    refreshQuickPhotoSelectionUi();
                }
            });
        }
        if (quickPhotoAllowBtn != null) {
            quickPhotoAllowBtn.setOnClickListener(new OnClickListener() {
                public void onClick(View v) {
                    if (!QuickPhotoHelper.requestPhotoPermission(
                            MainActivity.this, REQUEST_CODE_PHOTO_PERMISSION)) {
                        closeQuickPhotoTray();
                        openSystemImagePicker();
                    }
                }
            });
        }
    }

    private void toggleQuickPhotoTray() {
        if (quickPhotoTray != null && quickPhotoTray.getVisibility() == View.VISIBLE) {
            closeQuickPhotoTray();
        } else {
            openQuickPhotoTray();
        }
    }

    private void openQuickPhotoTray() {
        if (quickPhotoTray == null) {
            openSystemImagePicker();
            return;
        }
        hideKeyboard();
        if (previewWrapper != null) {
            previewWrapper.setVisibility(View.GONE);
        }
        quickPhotoTray.setVisibility(View.VISIBLE);
        if (!QuickPhotoHelper.hasPhotoPermission(this)) {
            showQuickPhotoState(getString(R.string.quick_photos_permission_needed),
                    Integer.parseInt(Build.VERSION.SDK) >= 23);
            if (!photoPermissionAutoRequested) {
                photoPermissionAutoRequested = true;
                QuickPhotoHelper.requestPhotoPermission(this, REQUEST_CODE_PHOTO_PERMISSION);
            }
            refreshQuickPhotoSelectionUi();
            return;
        }
        loadQuickPhotosIntoTray();
    }

    private void closeQuickPhotoTray() {
        quickPhotoLoadGen++;
        recycleQuickPhotoTrayBitmaps();
        if (quickPhotoTray != null) {
            quickPhotoTray.setVisibility(View.GONE);
        }
        if (previewWrapper != null) {
            boolean hasThumbs = previewContainer != null && previewContainer.getChildCount() > 0;
            previewWrapper.setVisibility(hasThumbs ? View.VISIBLE : View.GONE);
        }
    }

    private void recycleQuickPhotoTrayBitmaps() {
        for (int i = 0; i < quickPhotoTileViews.size(); i++) {
            View tile = quickPhotoTileViews.get(i);
            if (tile == null) continue;
            ImageView iv = (ImageView) tile.findViewById(R.id.quick_photo_image);
            if (iv != null) {
                Object tag = iv.getTag();
                iv.setTag(null);
                iv.setImageDrawable(null);
                if (tag instanceof Bitmap) {
                    Bitmap b = (Bitmap) tag;
                    if (!b.isRecycled()) b.recycle();
                }
            }
        }
        quickPhotoTileViews.clear();
        quickPhotoItems.clear();
        if (quickPhotoStrip != null) {
            quickPhotoStrip.removeAllViews();
        }
    }

    private void showQuickPhotoState(String message, boolean showAllowBtn) {
        if (quickPhotoStripWrapper != null) {
            quickPhotoStripWrapper.setVisibility(View.GONE);
        }
        if (quickPhotoStateBox != null) {
            quickPhotoStateBox.setVisibility(View.VISIBLE);
        }
        if (quickPhotoStateText != null) {
            quickPhotoStateText.setText(message == null ? "" : message);
        }
        if (quickPhotoAllowBtn != null) {
            quickPhotoAllowBtn.setVisibility(showAllowBtn ? View.VISIBLE : View.GONE);
        }
    }

    private void loadQuickPhotosIntoTray() {
        final int gen = ++quickPhotoLoadGen;
        recycleQuickPhotoTrayBitmaps();
        showQuickPhotoState(getString(R.string.quick_photos_loading), false);
        refreshQuickPhotoSelectionUi();

        final Context appCtx = getApplicationContext();
        final boolean watch = config != null && WatchUiHelper.isWatchMode(this, config.getWatchMode());
        final int tileSizePx = WatchUiHelper.dp(this, watch ? 82 : 94);
        final int tileMarginPx = WatchUiHelper.dp(this, 6);

        new Thread(new Runnable() {
            public void run() {
                final List<QuickPhotoHelper.PhotoItem> loaded =
                        QuickPhotoHelper.queryRecentPhotos(appCtx, MAX_QUICK_PHOTOS);
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (isFinishing() || gen != quickPhotoLoadGen || quickPhotoTray == null ||
                                quickPhotoTray.getVisibility() != View.VISIBLE) {
                            return;
                        }
                        if (loaded.isEmpty()) {
                            showQuickPhotoState(getString(R.string.quick_photos_empty), false);
                            refreshQuickPhotoSelectionUi();
                            return;
                        }
                        if (quickPhotoStateBox != null) quickPhotoStateBox.setVisibility(View.GONE);
                        if (quickPhotoStripWrapper != null) quickPhotoStripWrapper.setVisibility(View.VISIBLE);

                        for (int i = 0; i < loaded.size(); i++) {
                            final QuickPhotoHelper.PhotoItem item = loaded.get(i);
                            View tile = getLayoutInflater().inflate(
                                    R.layout.item_quick_photo, quickPhotoStrip, false);
                            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(tileSizePx, tileSizePx);
                            lp.setMargins(0, 0, tileMarginPx, 0);
                            tile.setLayoutParams(lp);
                            tile.setOnClickListener(new OnClickListener() {
                                public void onClick(View v) {
                                    toggleQuickPhotoSelection(item);
                                }
                            });
                            quickPhotoItems.add(item);
                            quickPhotoTileViews.add(tile);
                            if (quickPhotoStrip != null) {
                                quickPhotoStrip.addView(tile);
                            }
                        }
                        refreshQuickPhotoSelectionUi();
                    }
                });

                for (int i = 0; i < loaded.size(); i++) {
                    if (isFinishing() || gen != quickPhotoLoadGen) break;
                    final int idx = i;
                    final Bitmap thumb = QuickPhotoHelper.loadThumbnail(appCtx, loaded.get(i), tileSizePx);
                    if (thumb == null) continue;
                    runOnUiThread(new Runnable() {
                        public void run() {
                            if (isFinishing() || gen != quickPhotoLoadGen ||
                                    quickPhotoTray == null || quickPhotoTray.getVisibility() != View.VISIBLE ||
                                    idx >= quickPhotoTileViews.size()) {
                                if (!thumb.isRecycled()) thumb.recycle();
                                return;
                            }
                            View tile = quickPhotoTileViews.get(idx);
                            if (tile == null) {
                                if (!thumb.isRecycled()) thumb.recycle();
                                return;
                            }
                            ImageView iv = (ImageView) tile.findViewById(R.id.quick_photo_image);
                            if (iv != null) {
                                iv.setImageBitmap(thumb);
                                iv.setTag(thumb);
                            } else if (!thumb.isRecycled()) {
                                thumb.recycle();
                            }
                        }
                    });
                }
            }
        }).start();
    }

    private void toggleQuickPhotoSelection(QuickPhotoHelper.PhotoItem item) {
        if (item == null || item.uri == null) return;
        AttachmentQueue.Slot existing = attachmentQueue.findSlotBySourceKey(item.uriKey);
        if (existing != null) {
            View previewChild = null;
            if (previewContainer != null) {
                for (int i = 0; i < previewContainer.getChildCount(); i++) {
                    View child = previewContainer.getChildAt(i);
                    if (child != null && child.getTag() == existing) {
                        previewChild = child;
                        break;
                    }
                }
            }
            removeAttachment(previewChild, existing);
        } else {
            processSelectedImage(item.uri, item.uriKey);
        }
        refreshQuickPhotoSelectionUi();
    }

    private void refreshQuickPhotoSelectionUi() {
        if (quickPhotoTray == null) return;
        int totalSelected = attachmentQueue.getTotalActiveCount();
        if (quickPhotoTitle != null) {
            quickPhotoTitle.setText(totalSelected > 0 ?
                    getString(R.string.quick_photos_selected, totalSelected) :
                    getString(R.string.quick_photos_title));
        }
        if (quickPhotoClear != null) {
            quickPhotoClear.setVisibility(totalSelected > 0 ? View.VISIBLE : View.GONE);
        }
        int count = Math.min(quickPhotoItems.size(), quickPhotoTileViews.size());
        for (int i = 0; i < count; i++) {
            QuickPhotoHelper.PhotoItem item = quickPhotoItems.get(i);
            View tile = quickPhotoTileViews.get(i);
            if (item == null || tile == null) continue;
            int order = attachmentQueue.getSelectionOrder(item.uriKey);
            boolean loadingNow = attachmentQueue.isSourceLoading(item.uriKey);
            boolean selected = order > 0;

            View scrim = tile.findViewById(R.id.quick_photo_scrim);
            View border = tile.findViewById(R.id.quick_photo_border);
            ProgressBar loading = (ProgressBar) tile.findViewById(R.id.quick_photo_loading);
            TextView badge = (TextView) tile.findViewById(R.id.quick_photo_badge);

            if (scrim != null) scrim.setVisibility(selected ? View.VISIBLE : View.GONE);
            if (border != null) border.setVisibility(selected ? View.VISIBLE : View.GONE);
            if (loading != null) loading.setVisibility(loadingNow ? View.VISIBLE : View.GONE);
            if (badge != null) {
                badge.setText(selected ? String.valueOf(order) : "");
                badge.setBackgroundResource(selected ?
                        R.drawable.photo_bubble_selected : R.drawable.photo_bubble_unselected);
            }
        }
    }

    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == REQUEST_CODE_PHOTO_PERMISSION) {
            if (QuickPhotoHelper.hasPhotoPermission(this)) {
                if (quickPhotoTray != null && quickPhotoTray.getVisibility() == View.VISIBLE) {
                    loadQuickPhotosIntoTray();
                }
            } else if (quickPhotoTray != null && quickPhotoTray.getVisibility() == View.VISIBLE) {
                showQuickPhotoState(getString(R.string.quick_photos_permission_needed),
                        Integer.parseInt(Build.VERSION.SDK) >= 23);
            }
        }
    }

    private void resetUiIdleControls() {
        setSendButtonMode(false);
        if (input != null) input.setEnabled(true);
        if (attachBtn != null) attachBtn.setEnabled(true);
        setStatusBarState(false, null);
    }

    private void resetUIState() {
        isGenerating = false;
        adapter.notifyDataSetChanged();
        updateEmptyState();
        autoScroll = true;
        scrollToBottom();
        resetUiIdleControls();
    }

    private void updateStreamUI(final Message msg, final boolean thinkingEnabled, final boolean isFinal) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            runOnUiThread(new Runnable() {
                public void run() {
                    updateStreamUI(msg, thinkingEnabled, isFinal);
                }
            });
            return;
        }

        String displayContent;
        String displayThink;
        synchronized (bufferLock) {
            displayContent = cleanChannelTokens(contentBuffer.toString());
            displayThink = thinkBuffer.toString();
        }

        if (thinkingEnabled && displayThink.length() > 0) {
            msg.setContent("<think>" + displayThink + "</think>" + displayContent);
        } else {
            msg.setContent(displayContent);
        }

        int firstVis = msgList.getFirstVisiblePosition();
        int lastVis = msgList.getLastVisiblePosition();
        int count = adapter.getCount();
        int targetIndex = count - 1;
        if (targetIndex >= firstVis && targetIndex <= lastVis) {
            View view = msgList.getChildAt(targetIndex - firstVis);
            if (view != null) {
                TextView tvText = (TextView) view.findViewById(R.id.message_text);
                LinearLayout thinkLayout = (LinearLayout) view.findViewById(R.id.thinkingLayout);
                TextView tvThink = (TextView) view.findViewById(R.id.thinkingProcess);
                View vResponse = view.findViewById(R.id.response);

                if (tvText != null) {
                    tvText.setMovementMethod(LinkMovementMethod.getInstance());
                    tvText.setText(msg.getParsedDisplayContent(MainActivity.this, !isFinal));
                }

                if (thinkingEnabled) {
                    boolean hasThinkContent = displayThink.length() > 0;
                    if (hasThinkContent) {
                        thinkLayout.setVisibility(View.VISIBLE);
                        View noThink = view.findViewById(R.id.noThinking);
                        if (noThink != null) noThink.setVisibility(View.GONE);
                        if (tvThink != null) {
                            tvThink.setMovementMethod(LinkMovementMethod.getInstance());
                            tvThink.setText(msg.getParsedThinkContent(MainActivity.this, !isFinal));
                        }
                    } else {
                        thinkLayout.setVisibility(View.VISIBLE);
                        View noThink = view.findViewById(R.id.noThinking);
                        if (noThink != null) noThink.setVisibility(View.VISIBLE);
                    }
                } else {
                    if (thinkLayout != null) thinkLayout.setVisibility(View.GONE);
                }

                if (vResponse != null) {
                    vResponse.setVisibility((displayContent.length() > 0) ? View.VISIBLE : View.GONE);
                }
            }
        }

        if (autoScroll) scrollToBottom();
    }

    private static String cleanChannelTokens(String text) {
        if (text == null || text.length() == 0) return "";
        if (text.indexOf('<') == -1 && text.indexOf('t') == -1 && text.indexOf('T') == -1) {
            return text;
        }
        String cleaned = text.trim();
        if (cleaned.regionMatches(true, 0, "thought", 0, 7)) {
            cleaned = cleaned.substring(7).trim();
        }
        if (cleaned.startsWith("<|channel|>")) {
            cleaned = cleaned.substring(11).trim();
        } else if (cleaned.startsWith("<channel>")) {
            cleaned = cleaned.substring(9).trim();
        }
        return cleaned;
    }

    public static Bitmap decodeSampledBitmap(Context ctx, Uri uri, int reqW, int reqH) throws IOException {
        return decodeSampledBitmap(ctx, uri, reqW, reqH, false);
    }

    public static Bitmap decodeSampledBitmap(Context ctx, Uri uri, int reqW, int reqH, boolean lowMem) throws IOException {
        InputStream is = ctx.getContentResolver().openInputStream(uri);
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try {
            BitmapFactory.decodeStream(is, null, options);
        } finally {
            if (is != null) {
                try { is.close(); } catch (IOException ignored) {}
            }
        }

        options.inSampleSize = calculateInSampleSize(options, reqW, reqH);
        options.inJustDecodeBounds = false;
        if (lowMem) {
            options.inPreferredConfig = Bitmap.Config.RGB_565;
        }

        is = ctx.getContentResolver().openInputStream(uri);
        try {
            return BitmapFactory.decodeStream(is, null, options);
        } finally {
            if (is != null) {
                try { is.close(); } catch (IOException ignored) {}
            }
        }
    }

    public static int calculateInSampleSize(BitmapFactory.Options options, int reqW, int reqH) {
        final int height = options.outHeight;
        final int width = options.outWidth;
        int inSampleSize = 1;
        if (height > reqH || width > reqW) {
            if (width > height) {
                while ((width / inSampleSize) > reqW) {
                    inSampleSize *= 2;
                }
            } else {
                while ((height / inSampleSize) > reqH) {
                    inSampleSize *= 2;
                }
            }
        }
        return inSampleSize;
    }
}
