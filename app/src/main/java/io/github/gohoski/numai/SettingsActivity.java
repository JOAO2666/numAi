package io.github.gohoski.numai;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.text.ClipboardManager;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.net.URL;
import java.util.ArrayList;
import java.util.Scanner;

import io.github.gohoski.numai.api.ApiCallback;
import io.github.gohoski.numai.api.ApiError;
import io.github.gohoski.numai.api.ApiManager;
import io.github.gohoski.numai.api.ApiService;
import io.github.gohoski.numai.api.GeminiImageService;
import io.github.gohoski.numai.data.BackupManager;
import io.github.gohoski.numai.data.ConfigManager;
import io.github.gohoski.numai.model.Config;
import io.github.gohoski.numai.model.ModelInfo;
import io.github.gohoski.numai.model.ProviderSnapshot;
import io.github.gohoski.numai.mcp.McpAuthManager;
import io.github.gohoski.numai.mcp.McpCatalog;
import io.github.gohoski.numai.mcp.McpClient;
import io.github.gohoski.numai.mcp.McpConfigManager;
import io.github.gohoski.numai.ui.Loading;
import io.github.gohoski.numai.ui.ModelPickerDialog;
import io.github.gohoski.numai.ui.SettingsHelper;
import io.github.gohoski.numai.ui.StatsDialog;
import io.github.gohoski.numai.util.ModelCatalog;
import io.github.gohoski.numai.util.ModelLoadCoordinator;
import io.github.gohoski.numai.util.WatchUiHelper;

public class SettingsActivity extends Activity {
    private static final int REQUEST_CODE_IMPORT_KEY = 2;
    private static final int REQUEST_CODE_DRIVE_BACKUP = 4;
    private static final int REQUEST_CODE_DRIVE_RESTORE = 5;

    private static final String[] STYLE_VALUES = new String[]{
            "normal", "concise", "technical", "explanatory"
    };

    Context context;
    ConfigManager config;
    ApiService api;
    Spinner apiSpinner, chatSpinner, thinkSpinner, searchEngineSpinner;
    Spinner watchModeSpinner, responseStyleSpinner;
    EditText keyText;
    TextView providerHint;
    boolean fetched = false;
    ArrayList<String> fetchedModels = null;
    ArrayList<ModelInfo> fetchedModelInfos = new ArrayList<ModelInfo>();
    String lastChatModel, lastThinkModel;
    String activeProviderId;
    final ModelLoadCoordinator modelLoadCoordinator = new ModelLoadCoordinator();
    CheckBox shrinkThink, webSearch, webFetch, disableToolsImg, autoCollapseThinking;
    String systemPrompt;
    EditText updateDelay, geminiImageKey, geminiImageModel;
    Button fetchGeminiImageModels, pasteKeyBtn, testConnectionBtn;
    Button backupDriveExportBtn, backupDriveImportBtn, openStatsBtn;
    McpConfigManager mcpConfig;
    McpAuthManager mcpAuth;
    EditText mcpEndpoint, mcpCredential;
    CheckBox mcpEnabled, mcpAutoExecute;
    Button mcpConnect, mcpUseCredential, mcpDisconnect;
    TextView mcpStatus;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        context = this;
        config = ConfigManager.getInstance();
        final Config conf = config.getConfig();
        activeProviderId = config.getActiveProviderId();
        modelLoadCoordinator.switchProvider(activeProviderId);
        api = new ApiService(this);
        systemPrompt = conf.getSystemPrompt();

        View rootContent = findViewById(R.id.settings_root_content);
        if (rootContent != null && WatchUiHelper.isWatchMode(this, conf.getWatchMode())) {
            int pad = WatchUiHelper.dp(this, 6);
            rootContent.setPadding(pad, pad, pad, pad);
        }

        findViewById(R.id.cancel).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                Intent intent = new Intent(context, MainActivity.class);
                startActivity(intent);
                finish();
            }
        });

        providerHint = (TextView) findViewById(R.id.provider_hint);
        apiSpinner = (Spinner) findViewById(R.id.api_spinner);
        SettingsHelper.setupApiSpinner(context, apiSpinner, config, new SettingsHelper.ApiSelectionCallback() {
            @Override
            public void onApiSelected(String apiName) {
                switchProviderUi(ApiManager.getUrlByName(apiName));
            }
        });
        updateProviderHint(conf.getBaseUrl());

        keyText = (EditText) findViewById(R.id.apiKey);
        keyText.setText(conf.getApiKey());

        pasteKeyBtn = (Button) findViewById(R.id.paste_key);
        if (pasteKeyBtn != null) {
            pasteKeyBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    CharSequence clip = clipboard == null ? null : clipboard.getText();
                    if (clip == null || clip.toString().trim().length() == 0) {
                        Toast.makeText(context, R.string.clipboard_empty, Toast.LENGTH_SHORT).show();
                    } else {
                        keyText.setText(clip.toString().trim());
                        Toast.makeText(context, R.string.key_success, Toast.LENGTH_SHORT).show();
                    }
                }
            });
        }

        testConnectionBtn = (Button) findViewById(R.id.test_connection);
        if (testConnectionBtn != null) {
            testConnectionBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    testProviderConnection();
                }
            });
        }

        chatSpinner = (Spinner) findViewById(R.id.chat_spinner);
        lastChatModel = conf.getChatModel();
        setupModelSpinner(chatSpinner, lastChatModel);

        thinkSpinner = (Spinner) findViewById(R.id.think_spinner);
        lastThinkModel = conf.getThinkingModel();
        setupModelSpinner(thinkSpinner, lastThinkModel);

        chatSpinner.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View v, MotionEvent event) {
                if (event.getAction() == MotionEvent.ACTION_UP) {
                    loadModels(chatSpinner);
                    return true;
                }
                return false;
            }
        });
        thinkSpinner.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View v, MotionEvent event) {
                if (event.getAction() == MotionEvent.ACTION_UP) {
                    loadModels(thinkSpinner);
                    return true;
                }
                return false;
            }
        });

        if (fetchedModelInfos.isEmpty() &&
                !config.getActiveProviderSettings().getCachedModels().isEmpty()) {
            applyModelInfos(new ArrayList<ModelInfo>(
                    config.getActiveProviderSettings().getCachedModels()));
            fetched = true;
        }

        setupSmartwatchAndClaudeControls(conf);
        setupDriveAndStatsControls();

        shrinkThink = (CheckBox) findViewById(R.id.shrinkThinking);
        shrinkThink.setChecked(conf.getShrinkThink());

        webSearch = (CheckBox) findViewById(R.id.webSearch);
        webSearch.setChecked(conf.isWebSearchEnabled());

        webFetch = (CheckBox) findViewById(R.id.webFetch);
        webFetch.setChecked(conf.isWebFetchEnabled());

        disableToolsImg = (CheckBox) findViewById(R.id.disableToolsImg);
        disableToolsImg.setChecked(conf.isDisableToolsWithImage());

        searchEngineSpinner = (Spinner) findViewById(R.id.search_engine_spinner);
        searchEngineSpinner.setSelection("duckduckgo".equalsIgnoreCase(conf.getSearchEngine()) ? 1 : 0);

        updateDelay = (EditText) findViewById(R.id.update_delay);
        updateDelay.setText(conf.getUpdateDelay() + "");

        geminiImageKey = (EditText) findViewById(R.id.gemini_image_api_key);
        geminiImageKey.setText(config.getGeminiImageApiKey());
        geminiImageModel = (EditText) findViewById(R.id.gemini_image_model);
        geminiImageModel.setText(config.getGeminiImageModel());
        fetchGeminiImageModels = (Button) findViewById(R.id.fetch_gemini_image_models);
        fetchGeminiImageModels.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                fetchGeminiImageModels();
            }
        });

        setupMcp();

        // Restore saved instance state on rotation
        if (savedInstanceState != null) {
            if (savedInstanceState.containsKey("api_key") && keyText != null) {
                keyText.setText(savedInstanceState.getString("api_key"));
            }
            if (savedInstanceState.containsKey("system_prompt")) {
                systemPrompt = savedInstanceState.getString("system_prompt");
            }
            if (savedInstanceState.containsKey("update_delay") && updateDelay != null) {
                updateDelay.setText(savedInstanceState.getString("update_delay"));
            }
            if (savedInstanceState.containsKey("gemini_image_key") && geminiImageKey != null) {
                geminiImageKey.setText(savedInstanceState.getString("gemini_image_key"));
            }
            if (savedInstanceState.containsKey("gemini_image_model") && geminiImageModel != null) {
                geminiImageModel.setText(savedInstanceState.getString("gemini_image_model"));
            }
            if (savedInstanceState.containsKey("mcp_endpoint") && mcpEndpoint != null) {
                mcpEndpoint.setText(savedInstanceState.getString("mcp_endpoint"));
            }
            if (savedInstanceState.containsKey("mcp_enabled") && mcpEnabled != null) {
                mcpEnabled.setChecked(savedInstanceState.getBoolean("mcp_enabled"));
            }
            if (savedInstanceState.containsKey("mcp_auto_execute") && mcpAutoExecute != null) {
                mcpAutoExecute.setChecked(savedInstanceState.getBoolean("mcp_auto_execute"));
            }
            if (savedInstanceState.containsKey("shrink_think") && shrinkThink != null) {
                shrinkThink.setChecked(savedInstanceState.getBoolean("shrink_think"));
            }
            if (savedInstanceState.containsKey("web_search") && webSearch != null) {
                webSearch.setChecked(savedInstanceState.getBoolean("web_search"));
            }
            if (savedInstanceState.containsKey("web_fetch") && webFetch != null) {
                webFetch.setChecked(savedInstanceState.getBoolean("web_fetch"));
            }
            if (savedInstanceState.containsKey("disable_tools_img") && disableToolsImg != null) {
                disableToolsImg.setChecked(savedInstanceState.getBoolean("disable_tools_img"));
            }
            if (savedInstanceState.containsKey("auto_collapse_thinking") && autoCollapseThinking != null) {
                autoCollapseThinking.setChecked(savedInstanceState.getBoolean("auto_collapse_thinking"));
            }
            if (savedInstanceState.containsKey("watch_mode_pos") && watchModeSpinner != null) {
                watchModeSpinner.setSelection(savedInstanceState.getInt("watch_mode_pos"));
            }
            if (savedInstanceState.containsKey("response_style_pos") && responseStyleSpinner != null) {
                responseStyleSpinner.setSelection(savedInstanceState.getInt("response_style_pos"));
            }
            if (savedInstanceState.containsKey("search_engine_pos") && searchEngineSpinner != null) {
                searchEngineSpinner.setSelection(savedInstanceState.getInt("search_engine_pos"));
            }
            if (savedInstanceState.containsKey("api_spinner_pos") && apiSpinner != null) {
                apiSpinner.setSelection(savedInstanceState.getInt("api_spinner_pos"));
            }

            if (savedInstanceState.containsKey("last_chat_model")) {
                lastChatModel = savedInstanceState.getString("last_chat_model");
            }
            if (savedInstanceState.containsKey("last_think_model")) {
                lastThinkModel = savedInstanceState.getString("last_think_model");
            }
            fetchedModelInfos = new ArrayList<ModelInfo>(
                    config.getActiveProviderSettings().getCachedModels());
            fetched = savedInstanceState.getBoolean("fetched", false) &&
                    !fetchedModelInfos.isEmpty();
            if (fetched) {
                applyModelInfos(fetchedModelInfos);
            } else {
                setupModelSpinner(chatSpinner, lastChatModel);
                setupModelSpinner(thinkSpinner, lastThinkModel);
            }
        }

        findViewById(R.id.ok).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                final int selectedUpdateDelay = readUpdateDelay();
                if (selectedUpdateDelay < 0) return;
                saveGeminiImageSettings();
                if (!saveMcpSettings()) return;
                final String urlByName = ApiManager.normalizeUrl(
                        ApiManager.getUrlByName(apiSpinner.getSelectedItem().toString()));
                final String selectedProviderId = ApiManager.getIdByUrl(urlByName);
                config.selectProvider(selectedProviderId, urlByName);
                activeProviderId = selectedProviderId;
                config.updateApiKey(keyText.getText().toString());
                final int selectedWatchMode = watchModeSpinner != null ?
                        watchModeSpinner.getSelectedItemPosition() : 0;
                final String selectedStyle = readSelectedResponseStyle();
                final boolean selectedAutoCollapse = autoCollapseThinking == null ||
                        autoCollapseThinking.isChecked();

                if (fetched || config.getConfig().getChatModel().trim().length() > 0) {
                    config.setConfig(new Config(urlByName,
                            keyText.getText().toString(),
                            lastChatModel == null ? "" : lastChatModel,
                            lastThinkModel == null ? "" : lastThinkModel,
                            shrinkThink.isChecked(),
                            systemPrompt,
                            selectedUpdateDelay,
                            webSearch.isChecked(),
                            searchEngineSpinner.getSelectedItem().toString().toLowerCase(),
                            webFetch.isChecked(),
                            disableToolsImg.isChecked(),
                            selectedStyle,
                            selectedWatchMode,
                            selectedAutoCollapse));
                    Intent intent = new Intent(context, MainActivity.class);
                    startActivity(intent);
                    finish();
                } else if (!fetched) {
                    final Loading loading = new Loading(context);
                    final ModelLoadCoordinator.RequestToken token =
                            modelLoadCoordinator.begin(activeProviderId);
                    api.getModelInfos(new ApiCallback<ArrayList<ModelInfo>>() {
                        @Override
                        public void onSuccess(ArrayList<ModelInfo> models) {
                            if (!modelLoadCoordinator.accepts(token)) {
                                loading.dismiss();
                                return;
                            }
                            config.replaceModelCache(activeProviderId, models);
                            String chatModel = ModelCatalog.validSelection("", models, false);
                            String thinkingModel = ModelCatalog.validSelection("", models, true);
                            config.setConfig(new Config(urlByName,
                                    keyText.getText().toString(),
                                    chatModel,
                                    thinkingModel,
                                    shrinkThink.isChecked(),
                                    systemPrompt,
                                    selectedUpdateDelay,
                                    webSearch.isChecked(),
                                    searchEngineSpinner.getSelectedItem().toString().toLowerCase(),
                                    webFetch.isChecked(),
                                    disableToolsImg.isChecked(),
                                    selectedStyle,
                                    selectedWatchMode,
                                    selectedAutoCollapse));
                            loading.dismiss();
                            Intent intent = new Intent(context, MainActivity.class);
                            startActivity(intent);
                            finish();
                        }

                        @Override
                        public void onError(ApiError error) {
                            Toast.makeText(context, error.getMessage(), Toast.LENGTH_LONG).show();
                            loading.dismiss();
                        }
                    });
                }
            }
        });

        findViewById(R.id.changeSystemPrompt).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                final EditText edittext = new EditText(context);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.FILL_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                );
                params.setMargins(20, 10, 20, 10);
                edittext.setLayoutParams(params);
                edittext.setSingleLine(false);
                edittext.setMinLines(4);
                edittext.setTextSize(14);
                edittext.setPadding(10, 10, 10, 10);
                edittext.setText(systemPrompt);
                new AlertDialog.Builder(context)
                        .setTitle(R.string.change_system)
                        .setView(edittext)
                        .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialogInterface, int i) {
                                systemPrompt = edittext.getText().toString();
                            }
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
            }
        });

        findViewById(R.id.from_file).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                intent.setType("text/plain");
                startActivityForResult(Intent.createChooser(intent, getString(R.string.select_txt)), REQUEST_CODE_IMPORT_KEY);
            }
        });
        handleMcpIntent(getIntent());
    }

    private void setupSmartwatchAndClaudeControls(Config conf) {
        watchModeSpinner = (Spinner) findViewById(R.id.watch_mode_spinner);
        if (watchModeSpinner != null) {
            String[] watchModes = new String[]{
                    getString(R.string.watch_mode_auto),
                    getString(R.string.watch_mode_on),
                    getString(R.string.watch_mode_off)
            };
            ArrayAdapter<String> adapter = new ArrayAdapter<String>(
                    this, android.R.layout.simple_spinner_item, watchModes);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            watchModeSpinner.setAdapter(adapter);
            int mode = conf.getWatchMode();
            watchModeSpinner.setSelection((mode >= 0 && mode < watchModes.length) ? mode : 0);
        }

        responseStyleSpinner = (Spinner) findViewById(R.id.response_style_spinner);
        if (responseStyleSpinner != null) {
            String[] styles = new String[]{
                    getString(R.string.response_style_normal),
                    getString(R.string.response_style_concise),
                    getString(R.string.response_style_technical),
                    getString(R.string.response_style_explanatory)
            };
            ArrayAdapter<String> adapter = new ArrayAdapter<String>(
                    this, android.R.layout.simple_spinner_item, styles);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            responseStyleSpinner.setAdapter(adapter);
            int stylePos = 0;
            String currentStyle = conf.getResponseStyle();
            for (int i = 0; i < STYLE_VALUES.length; i++) {
                if (STYLE_VALUES[i].equalsIgnoreCase(currentStyle)) {
                    stylePos = i;
                    break;
                }
            }
            responseStyleSpinner.setSelection(stylePos);
        }

        autoCollapseThinking = (CheckBox) findViewById(R.id.auto_collapse_thinking);
        if (autoCollapseThinking != null) {
            autoCollapseThinking.setChecked(conf.isAutoCollapseThinking());
        }
    }

    private String readSelectedResponseStyle() {
        if (responseStyleSpinner == null) return "normal";
        int pos = responseStyleSpinner.getSelectedItemPosition();
        if (pos >= 0 && pos < STYLE_VALUES.length) return STYLE_VALUES[pos];
        return "normal";
    }

    private void setupDriveAndStatsControls() {
        backupDriveExportBtn = (Button) findViewById(R.id.backup_drive_export);
        if (backupDriveExportBtn != null) {
            backupDriveExportBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    String json = BackupManager.buildFullBackupJson(SettingsActivity.this);
                    if (!BackupManager.launchSaveToDrive(SettingsActivity.this,
                            "numAi-backup.json", "application/json", REQUEST_CODE_DRIVE_BACKUP)) {
                        BackupManager.shareTextToDrive(SettingsActivity.this,
                                getString(R.string.drive_backup), json);
                    }
                }
            });
        }

        backupDriveImportBtn = (Button) findViewById(R.id.backup_drive_import);
        if (backupDriveImportBtn != null) {
            backupDriveImportBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    BackupManager.launchRestoreFromDrive(SettingsActivity.this,
                            REQUEST_CODE_DRIVE_RESTORE);
                }
            });
        }

        openStatsBtn = (Button) findViewById(R.id.open_stats);
        if (openStatsBtn != null) {
            openStatsBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    StatsDialog.show(SettingsActivity.this);
                }
            });
        }
    }

    private void updateProviderHint(String baseUrl) {
        if (providerHint == null) return;
        if (ApiManager.isGeminiNativeUrl(baseUrl)) {
            providerHint.setText(R.string.google_ai_studio_native_hint);
            providerHint.setVisibility(View.VISIBLE);
        } else {
            providerHint.setVisibility(View.GONE);
        }
    }

    private void testProviderConnection() {
        final String key = keyText == null ? "" : keyText.getText().toString().trim();
        if (key.length() == 0) {
            Toast.makeText(this, R.string.api_key_required_short, Toast.LENGTH_SHORT).show();
            return;
        }
        final String url = ApiManager.normalizeUrl(
                ApiManager.getUrlByName(apiSpinner.getSelectedItem().toString()));
        final String providerId = ApiManager.getIdByUrl(url);
        final ProviderSnapshot snapshot = new ProviderSnapshot(
                providerId, url, key, lastChatModel, lastThinkModel,
                shrinkThink != null && shrinkThink.isChecked(),
                systemPrompt, 250, true, "bing", true, true, readSelectedResponseStyle());

        final Loading loading = new Loading(context);
        final ModelLoadCoordinator.RequestToken token = modelLoadCoordinator.begin(providerId);
        api.getModelInfos(snapshot, new ApiCallback<ArrayList<ModelInfo>>() {
            @Override
            public void onSuccess(ArrayList<ModelInfo> models) {
                loading.dismiss();
                if (!modelLoadCoordinator.accepts(token)) return;
                config.selectProvider(providerId, url);
                activeProviderId = providerId;
                config.updateApiKey(key);
                config.replaceModelCache(providerId, models);
                applyModelInfos(models);
                fetched = true;
                Toast.makeText(context, getString(R.string.connection_ok, models.size()),
                        Toast.LENGTH_LONG).show();
            }

            @Override
            public void onError(ApiError error) {
                loading.dismiss();
                Toast.makeText(context, getString(R.string.connection_failed,
                        error.getMessage()), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void setupMcp() {
        mcpConfig = McpConfigManager.getInstance(this);
        mcpAuth = new McpAuthManager(this);
        mcpEndpoint = (EditText) findViewById(R.id.mcp_endpoint);
        mcpCredential = (EditText) findViewById(R.id.mcp_credential);
        mcpEnabled = (CheckBox) findViewById(R.id.mcp_enabled);
        mcpAutoExecute = (CheckBox) findViewById(R.id.mcp_auto_execute);
        mcpConnect = (Button) findViewById(R.id.mcp_connect);
        mcpUseCredential = (Button) findViewById(R.id.mcp_use_credential);
        mcpDisconnect = (Button) findViewById(R.id.mcp_disconnect);
        mcpStatus = (TextView) findViewById(R.id.mcp_status);
        mcpEndpoint.setText(mcpConfig.getEndpoint());
        mcpCredential.setText(mcpConfig.getServerCredential());
        mcpEnabled.setChecked(mcpConfig.isEnabled());
        mcpAutoExecute.setChecked(mcpConfig.isAutoExecute());

        mcpAutoExecute.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                if (mcpAutoExecute.isChecked() && !mcpConfig.isWarningAccepted()) {
                    new AlertDialog.Builder(SettingsActivity.this)
                            .setTitle(R.string.mcp_auto_title)
                            .setMessage(R.string.mcp_auto_warning)
                            .setPositiveButton(android.R.string.ok,
                                    new DialogInterface.OnClickListener() {
                                public void onClick(DialogInterface dialog, int which) {
                                    mcpConfig.setWarningAccepted(true);
                                }
                            })
                            .setNegativeButton(android.R.string.cancel,
                                    new DialogInterface.OnClickListener() {
                                public void onClick(DialogInterface dialog, int which) {
                                    mcpAutoExecute.setChecked(false);
                                }
                            }).show();
                }
            }
        });

        mcpConnect.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) { connectMcp(); }
        });
        mcpUseCredential.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) { connectMcpWithCredential(); }
        });
        mcpDisconnect.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                mcpConfig.clearAuthorization();
                mcpEnabled.setChecked(false);
                mcpAutoExecute.setChecked(false);
                mcpCredential.setText("");
                updateMcpControls(false, getString(R.string.mcp_disconnected));
            }
        });

        if (mcpConfig.isConnected()) refreshMcpStatus();
        else updateMcpControls(false, getString(R.string.mcp_disconnected));
    }

    private void connectMcp() {
        String endpoint = mcpEndpoint.getText().toString().trim();
        if (!validateMcpEndpoint(endpoint)) return;
        boolean endpointChanged = !endpoint.equals(mcpConfig.getEndpoint());
        mcpConfig.setEndpoint(endpoint);
        if (endpointChanged) {
            mcpEnabled.setChecked(false);
            mcpAutoExecute.setChecked(false);
        }
        mcpConfig.clearServerCredential();
        mcpCredential.setText("");
        updateMcpControls(true, getString(R.string.mcp_connecting));
        mcpAuth.startAuthorization(endpoint, authCallback());
    }

    private void connectMcpWithCredential() {
        String endpoint = mcpEndpoint.getText().toString().trim();
        if (!validateMcpEndpoint(endpoint)) return;
        String credential = mcpCredential.getText().toString().trim();
        if (credential.length() == 0) {
            Toast.makeText(this, R.string.mcp_credential_required,
                    Toast.LENGTH_SHORT).show();
            return;
        }
        boolean endpointChanged = !endpoint.equals(mcpConfig.getEndpoint());
        mcpConfig.setEndpoint(endpoint);
        if (endpointChanged) {
            mcpEnabled.setChecked(false);
            mcpAutoExecute.setChecked(false);
        }
        mcpConfig.clearOAuthAuthorization();
        mcpConfig.setServerCredential(credential);
        refreshMcpStatus();
    }

    private boolean validateMcpEndpoint(String endpoint) {
        if (endpoint == null || endpoint.trim().length() == 0) {
            Toast.makeText(this, R.string.mcp_endpoint_required,
                    Toast.LENGTH_SHORT).show();
            return false;
        }
        try {
            URL url = new URL(endpoint);
            if (!"https".equalsIgnoreCase(url.getProtocol()) ||
                    url.getHost() == null || url.getHost().length() == 0) {
                throw new Exception();
            }
            return true;
        } catch (Exception error) {
            Toast.makeText(this, R.string.bad_url, Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    private McpAuthManager.Callback authCallback() {
        return new McpAuthManager.Callback() {
            public void onBrowserOpened() {
                updateMcpControls(false, getString(R.string.mcp_browser_opened));
            }

            public void onConnected() {
                mcpEnabled.setChecked(true);
                refreshMcpStatus();
            }

            public void onError(String message) {
                mcpEnabled.setChecked(false);
                updateMcpControls(false, getString(R.string.mcp_failed, message));
            }
        };
    }

    private void handleMcpIntent(Intent intent) {
        if (mcpAuth != null && mcpAuth.isCallback(intent)) {
            updateMcpControls(true, getString(R.string.mcp_connecting));
            mcpAuth.handleCallback(intent, authCallback());
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleMcpIntent(intent);
    }

    private void refreshMcpStatus() {
        updateMcpControls(true, getString(R.string.mcp_connecting));
        final String endpoint = mcpConfig.getEndpoint();
        new Thread(new Runnable() {
            public void run() {
                try {
                    final McpCatalog catalog = new McpClient(SettingsActivity.this,
                            endpoint).listTools();
                    runOnUiThread(new Runnable() {
                        public void run() {
                            mcpConfig.setEnabled(true);
                            mcpEnabled.setChecked(true);
                            updateMcpControls(false,
                                    getString(R.string.mcp_connected, catalog.size()));
                        }
                    });
                } catch (final Exception error) {
                    runOnUiThread(new Runnable() {
                        public void run() {
                            mcpConfig.setEnabled(false);
                            mcpEnabled.setChecked(false);
                            updateMcpControls(false, getString(R.string.mcp_failed,
                                    error.getMessage() == null ? "MCP error" :
                                            error.getMessage()));
                        }
                    });
                }
            }
        }).start();
    }

    private void updateMcpControls(boolean busy, String status) {
        if (mcpStatus != null) mcpStatus.setText(status);
        if (mcpConnect != null) mcpConnect.setEnabled(!busy);
        if (mcpUseCredential != null) mcpUseCredential.setEnabled(!busy);
        if (mcpDisconnect != null) mcpDisconnect.setEnabled(!busy &&
                mcpConfig != null && mcpConfig.isConnected());
        if (mcpEnabled != null) mcpEnabled.setEnabled(!busy &&
                mcpConfig != null && mcpConfig.isConnected());
        if (mcpAutoExecute != null) mcpAutoExecute.setEnabled(!busy &&
                mcpConfig != null && mcpConfig.isConnected());
        if (mcpEndpoint != null) mcpEndpoint.setEnabled(!busy);
        if (mcpCredential != null) mcpCredential.setEnabled(!busy);
    }

    private boolean saveMcpSettings() {
        if (mcpConfig == null || mcpEndpoint == null || mcpEnabled == null ||
                mcpAutoExecute == null) return true;
        String endpoint = mcpEndpoint.getText().toString().trim();
        String credential = mcpCredential == null ? "" :
                mcpCredential.getText().toString();
        if ((mcpEnabled.isChecked() || credential.trim().length() > 0) &&
                !validateMcpEndpoint(endpoint)) return false;
        mcpConfig.setEndpoint(endpoint);
        if (mcpCredential != null) {
            mcpConfig.setServerCredential(credential);
        }
        boolean enabled = mcpEnabled.isChecked() && mcpConfig.isConnected();
        mcpConfig.setEnabled(enabled);
        mcpConfig.setAutoExecute(enabled && mcpAutoExecute.isChecked());
        if (!enabled) mcpEnabled.setChecked(false);
        if (!enabled) mcpAutoExecute.setChecked(false);
        return true;
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (keyText != null) {
            outState.putString("api_key", keyText.getText().toString());
        }
        if (systemPrompt != null) {
            outState.putString("system_prompt", systemPrompt);
        }
        if (updateDelay != null) {
            outState.putString("update_delay", updateDelay.getText().toString());
        }
        if (geminiImageKey != null) {
            outState.putString("gemini_image_key", geminiImageKey.getText().toString());
        }
        if (geminiImageModel != null) {
            outState.putString("gemini_image_model", geminiImageModel.getText().toString());
        }
        if (mcpEndpoint != null) {
            outState.putString("mcp_endpoint", mcpEndpoint.getText().toString());
        }
        if (mcpEnabled != null) {
            outState.putBoolean("mcp_enabled", mcpEnabled.isChecked());
        }
        if (mcpAutoExecute != null) {
            outState.putBoolean("mcp_auto_execute", mcpAutoExecute.isChecked());
        }
        if (shrinkThink != null) {
            outState.putBoolean("shrink_think", shrinkThink.isChecked());
        }
        if (webSearch != null) {
            outState.putBoolean("web_search", webSearch.isChecked());
        }
        if (webFetch != null) {
            outState.putBoolean("web_fetch", webFetch.isChecked());
        }
        if (disableToolsImg != null) {
            outState.putBoolean("disable_tools_img", disableToolsImg.isChecked());
        }
        if (autoCollapseThinking != null) {
            outState.putBoolean("auto_collapse_thinking", autoCollapseThinking.isChecked());
        }
        if (watchModeSpinner != null) {
            outState.putInt("watch_mode_pos", watchModeSpinner.getSelectedItemPosition());
        }
        if (responseStyleSpinner != null) {
            outState.putInt("response_style_pos", responseStyleSpinner.getSelectedItemPosition());
        }
        if (searchEngineSpinner != null) {
            outState.putInt("search_engine_pos", searchEngineSpinner.getSelectedItemPosition());
        }
        if (apiSpinner != null) {
            outState.putInt("api_spinner_pos", apiSpinner.getSelectedItemPosition());
        }
        outState.putBoolean("fetched", fetched);
        outState.putString("last_chat_model", lastChatModel);
        outState.putString("last_think_model", lastThinkModel);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (resultCode != RESULT_OK || data == null) return;
        final Uri uri = data.getData();
        if (uri == null) return;

        if (requestCode == REQUEST_CODE_IMPORT_KEY) {
            try {
                InputStream is = getContentResolver().openInputStream(uri);
                keyText.setText(new Scanner(is, "UTF-8").useDelimiter("\\A").next().trim());
                Toast.makeText(this, R.string.key_success, Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                e.printStackTrace();
                Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        } else if (requestCode == REQUEST_CODE_DRIVE_BACKUP) {
            new Thread(new Runnable() {
                public void run() {
                    try {
                        String json = BackupManager.buildFullBackupJson(SettingsActivity.this);
                        BackupManager.writeTextToUri(SettingsActivity.this, uri, json);
                        runOnUiThread(new Runnable() {
                            public void run() {
                                Toast.makeText(SettingsActivity.this, R.string.backup_saved,
                                        Toast.LENGTH_SHORT).show();
                            }
                        });
                    } catch (final Exception e) {
                        runOnUiThread(new Runnable() {
                            public void run() {
                                Toast.makeText(SettingsActivity.this,
                                        getString(R.string.backup_failed, e.getMessage()),
                                        Toast.LENGTH_LONG).show();
                            }
                        });
                    }
                }
            }).start();
        } else if (requestCode == REQUEST_CODE_DRIVE_RESTORE) {
            new Thread(new Runnable() {
                public void run() {
                    try {
                        String raw = BackupManager.readTextFromUri(SettingsActivity.this, uri);
                        final int count = BackupManager.restoreFullBackupJson(SettingsActivity.this, raw);
                        runOnUiThread(new Runnable() {
                            public void run() {
                                Toast.makeText(SettingsActivity.this,
                                        getString(R.string.backup_restored, count),
                                        Toast.LENGTH_LONG).show();
                                recreateCompat();
                            }
                        });
                    } catch (final Exception e) {
                        runOnUiThread(new Runnable() {
                            public void run() {
                                Toast.makeText(SettingsActivity.this,
                                        getString(R.string.backup_restore_failed, e.getMessage()),
                                        Toast.LENGTH_LONG).show();
                            }
                        });
                    }
                }
            }).start();
        }
    }

    private void recreateCompat() {
        Intent intent = new Intent(this, SettingsActivity.class);
        startActivity(intent);
        finish();
    }

    private void switchProviderUi(String baseUrl) {
        String normalizedBase = ApiManager.normalizeUrl(baseUrl);
        updateProviderHint(normalizedBase);
        String nextProviderId = ApiManager.getIdByUrl(normalizedBase);
        if (nextProviderId.equals(activeProviderId) && keyText == null) return;
        if (nextProviderId.equals(activeProviderId) && chatSpinner != null &&
                config.getConfig().getBaseUrl().equals(normalizedBase)) return;

        modelLoadCoordinator.switchProvider(nextProviderId);
        config.selectProvider(nextProviderId, normalizedBase);
        activeProviderId = nextProviderId;
        fetched = false;
        fetchedModels = null;
        fetchedModelInfos = new ArrayList<ModelInfo>(
                config.getActiveProviderSettings().getCachedModels());

        if (keyText != null) keyText.setText(config.getConfig().getApiKey());
        lastChatModel = config.getConfig().getChatModel();
        lastThinkModel = config.getConfig().getThinkingModel();
        if (chatSpinner != null) setupModelSpinner(chatSpinner, lastChatModel);
        if (thinkSpinner != null) setupModelSpinner(thinkSpinner, lastThinkModel);
        if (!fetchedModelInfos.isEmpty()) {
            applyModelInfos(fetchedModelInfos);
            fetched = true;
        }
    }

    private void setupModelSpinner(final Spinner spinner, final String initialModel) {
        final ArrayList<String> options = new ArrayList<String>();
        if (initialModel != null && initialModel.length() > 0) options.add(initialModel);
        options.add(getString(R.string.other));
        final ArrayAdapter<String> adapter = new ArrayAdapter<String>(
                context,
                android.R.layout.simple_spinner_item,
                options
        );
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> adapterView, View view, int i, long l) {
                String selected = adapterView.getItemAtPosition(i).toString();
                if (selected.equals(getString(R.string.other))) {
                    if (spinner == chatSpinner) {
                        showModelDialog(spinner, lastChatModel);
                    } else {
                        showModelDialog(spinner, lastThinkModel);
                    }
                } else if (spinner == chatSpinner) {
                    lastChatModel = selected;
                } else {
                    lastThinkModel = selected;
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> adapterView) {
            }
        });
    }

    private void applyModelInfos(ArrayList<ModelInfo> models) {
        fetchedModelInfos = new ArrayList<ModelInfo>(models);
        fetchedModels = new ArrayList<String>();
        for (int i = 0; i < models.size(); i++) fetchedModels.add(models.get(i).getId());
        lastChatModel = ModelCatalog.validSelection(lastChatModel, models, false);
        lastThinkModel = ModelCatalog.validSelection(lastThinkModel, models, true);
        setSpinnerModels(chatSpinner, lastChatModel);
        setSpinnerModels(thinkSpinner, lastThinkModel);
    }

    private void setSpinnerModels(Spinner spinner, String selected) {
        if (spinner == null) return;
        ArrayList<String> options = new ArrayList<String>();
        // The searchable picker owns the full catalog. Keeping hundreds of
        // model names in both Spinner adapters wastes memory and makes the
        // native drop-down sluggish on legacy devices.
        if (selected != null && selected.length() > 0) options.add(selected);
        options.add(getString(R.string.other));
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(
                context, android.R.layout.simple_spinner_item, options);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        int position = options.indexOf(selected);
        if (position >= 0) spinner.setSelection(position);
    }

    private void showModelDialog(final Spinner spinner, final String previousModel) {
        final boolean[] accepted = {false};
        final EditText edittext = new EditText(context);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.FILL_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        params.setMargins(20, 10, 20, 10);
        edittext.setLayoutParams(params);
        edittext.setSingleLine();
        edittext.setTextSize(14);
        edittext.setPadding(10, 10, 10, 10);
        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(R.string.other)
                .setMessage(R.string.custom_model)
                .setView(edittext)
                .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialogInterface, int i) {
                        String model = edittext.getText().toString().trim();
                        if (model.length() == 0 || model.equals(getString(R.string.other))) {
                            Toast.makeText(context, R.string.bad_model, Toast.LENGTH_SHORT).show();
                            restoreModelSelection(spinner, previousModel);
                            return;
                        }
                        accepted[0] = true;
                        ArrayAdapter adapter = (ArrayAdapter) spinner.getAdapter();
                        if (indexOfItem(adapter, model) < 0) {
                            adapter.add(model);
                        }
                        spinner.setSelection(indexOfItem(adapter, model));
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface dialogInterface) {
                if (!accepted[0]) {
                    restoreModelSelection(spinner, previousModel);
                }
            }
        });
        dialog.show();
    }

    private void restoreModelSelection(Spinner spinner, String model) {
        ArrayAdapter adapter = (ArrayAdapter) spinner.getAdapter();
        int index = indexOfItem(adapter, model);
        spinner.setSelection(index >= 0 ? index : 0);
    }

    private int indexOfItem(ArrayAdapter adapter, String item) {
        for (int i = 0; i < adapter.getCount(); i++) {
            if (adapter.getItem(i).toString().equals(item)) {
                return i;
            }
        }
        return -1;
    }

    private void saveGeminiImageSettings() {
        if (geminiImageKey != null) {
            config.updateGeminiImageApiKey(geminiImageKey.getText().toString());
        }
        if (geminiImageModel != null) {
            config.updateGeminiImageModel(geminiImageModel.getText().toString());
        }
    }

    private int readUpdateDelay() {
        try {
            int value = Integer.parseInt(updateDelay.getText().toString().trim());
            if (value < 10 || value > 10000) throw new NumberFormatException();
            return value;
        } catch (Exception ignored) {
            Toast.makeText(context, R.string.invalid_update_delay,
                    Toast.LENGTH_SHORT).show();
            updateDelay.requestFocus();
            return -1;
        }
    }

    private void fetchGeminiImageModels() {
        // Save the text currently on screen so a newly pasted key can be used immediately.
        saveGeminiImageSettings();
        final Loading loading = new Loading(context);
        GeminiImageService gemini = new GeminiImageService(context);
        gemini.getAvailableImageModels(new ApiCallback<ArrayList<String>>() {
            @Override
            public void onSuccess(final ArrayList<String> models) {
                loading.dismiss();
                if (models == null || models.isEmpty()) {
                    Toast.makeText(context, R.string.gemini_image_models_empty, Toast.LENGTH_LONG).show();
                    return;
                }
                final String[] modelNames = models.toArray(new String[models.size()]);
                new AlertDialog.Builder(context)
                        .setTitle(R.string.choose_gemini_image_model)
                        .setItems(modelNames, new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                if (which >= 0 && which < modelNames.length) {
                                    geminiImageModel.setText(modelNames[which]);
                                }
                            }
                        })
                        .show();
            }

            @Override
            public void onError(ApiError error) {
                loading.dismiss();
                Toast.makeText(context, error.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void loadModels(final Spinner spinner) {
        if (fetched && !fetchedModelInfos.isEmpty()) {
            showModelPicker(spinner);
            return;
        }
        // Save current typed key & selected provider URL so loadModels tests what's on screen
        final String selectedUrl = ApiManager.normalizeUrl(
                ApiManager.getUrlByName(apiSpinner.getSelectedItem().toString()));
        final String selectedProviderId = ApiManager.getIdByUrl(selectedUrl);
        config.selectProvider(selectedProviderId, selectedUrl);
        activeProviderId = selectedProviderId;
        if (keyText != null) {
            config.updateApiKey(keyText.getText().toString());
        }

        final ModelLoadCoordinator.RequestToken token =
                modelLoadCoordinator.begin(activeProviderId);
        final Loading loading = new Loading(context);
        api.getModelInfos(new ApiCallback<ArrayList<ModelInfo>>() {
            @Override
            public void onSuccess(ArrayList<ModelInfo> result) {
                loading.dismiss();
                if (!modelLoadCoordinator.accepts(token)) return;
                config.replaceModelCache(activeProviderId, result);
                applyModelInfos(result);
                fetched = true;
                showModelPicker(spinner);
            }

            @Override
            public void onError(ApiError error) {
                loading.dismiss();
                if (!modelLoadCoordinator.accepts(token)) return;
                Toast.makeText(context, getString(R.string.models_load_failed,
                        ApiManager.getNameByUrl(config.getConfig().getBaseUrl()),
                        error.getMessage()), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void showModelPicker(final Spinner spinner) {
        boolean thinking = spinner == thinkSpinner;
        ModelPickerDialog.show(context,
                thinking ? getString(R.string.thinking_model) : getString(R.string.chat_model),
                fetchedModelInfos, thinking ? lastThinkModel : lastChatModel,
                new ModelPickerDialog.Callback() {
                    public void onModelSelected(ModelInfo model) {
                        if (spinner == chatSpinner) {
                            lastChatModel = model.getId();
                        } else {
                            lastThinkModel = model.getId();
                        }
                        setupModelSpinner(spinner, model.getId());
                    }

                    public void onRefreshRequested() {
                        config.invalidateModelCache(activeProviderId);
                        fetched = false;
                        fetchedModelInfos = new ArrayList<ModelInfo>();
                        loadModels(spinner);
                    }
                });
    }
}
