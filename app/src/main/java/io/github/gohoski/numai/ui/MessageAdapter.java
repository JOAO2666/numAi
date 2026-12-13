package io.github.gohoski.numai.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.text.method.LinkMovementMethod;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import cc.nnproject.json.JSON;
import cc.nnproject.json.JSONArray;
import cc.nnproject.json.JSONException;
import cc.nnproject.json.JSONObject;
import io.github.gohoski.numai.ChatProcessingService;
import io.github.gohoski.numai.MainActivity;
import io.github.gohoski.numai.R;
import io.github.gohoski.numai.data.ConfigManager;
import io.github.gohoski.numai.data.StatsManager;
import io.github.gohoski.numai.model.Message;
import io.github.gohoski.numai.model.Role;
import io.github.gohoski.numai.util.WatchUiHelper;

public class MessageAdapter extends ArrayAdapter<Message> {
    private static final int VIEW_TYPE_SENT = 0;
    private static final int VIEW_TYPE_RECEIVED = 1;
    private static final int MAX_THUMB_CACHE_ENTRIES = 12;

    private final Context context;
    private final List<Message> rawMessages;
    private final Set<String> expandedThinkingIds = new HashSet<String>();
    private final Set<String> collapsedThinkingIds = new HashSet<String>();
    private final Map<String, Bitmap> thumbCache =
            new LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Bitmap> eldest) {
                    return size() > MAX_THUMB_CACHE_ENTRIES;
                }
            };

    public MessageAdapter(Context context, List<Message> messages) {
        super(context, R.layout.message_sent, filterMessages(messages));
        Log.d("MessageAdapter", "Created adapter with " + messages.size() + " messages");
        this.context = context;
        this.rawMessages = messages;
    }

    private static List<Message> filterMessages(List<Message> messages) {
        List<Message> filtered = new ArrayList<Message>();
        if (messages != null) {
            for (int i = 0; i < messages.size(); i++) {
                Message msg = messages.get(i);
                if (msg.getRoleEnum() != Role.TOOL) {
                    filtered.add(msg);
                }
            }
        }
        return filtered;
    }

    @Override
    public void notifyDataSetChanged() {
        setNotifyOnChange(false);
        clear();
        List<Message> filtered = filterMessages(rawMessages);
        for (int i = 0; i < filtered.size(); i++) {
            add(filtered.get(i));
        }
        setNotifyOnChange(true);
        super.notifyDataSetChanged();
    }

    @Override
    public int getItemViewType(int position) {
        return getItem(position).isSent() ? VIEW_TYPE_SENT : VIEW_TYPE_RECEIVED;
    }

    @Override
    public int getViewTypeCount() {
        return 2;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        Message message = getItem(position);
        int viewType = getItemViewType(position);

        if (viewType == VIEW_TYPE_SENT) {
            return getSentView(position, convertView, parent, message);
        } else {
            return getReceivedView(position, convertView, parent, message);
        }
    }

    private View getSentView(int position, View convertView, ViewGroup parent, Message message) {
        SentViewHolder holder;

        if (convertView == null) {
            convertView = LayoutInflater.from(getContext())
                    .inflate(R.layout.message_sent, parent, false);

            holder = new SentViewHolder();
            holder.messageText = (TextView) convertView.findViewById(R.id.message_text);
            holder.sentImagesContainer = (LinearLayout) convertView.findViewById(R.id.sent_images_container);
            convertView.setTag(holder);
        } else {
            holder = (SentViewHolder) convertView.getTag();
        }

        boolean watchMode = isWatchMode();
        int pad = WatchUiHelper.dp(context, watchMode ? 4 : 6);
        convertView.setPadding(pad, pad, pad, pad);
        holder.messageText.setTextSize(watchMode ? 13f : 14f);

        List<String> images = message.getInputImages();
        if (holder.sentImagesContainer != null) {
            if (images != null && !images.isEmpty()) {
                holder.sentImagesContainer.setVisibility(View.VISIBLE);
                holder.sentImagesContainer.removeAllViews();
                LayoutInflater inflater = LayoutInflater.from(context);
                boolean isSending = isMessageSending(message);
                boolean isError = message.isError();
                int thumbSize = WatchUiHelper.dp(context, watchMode ? 50 : 64);

                for (int i = 0; i < images.size(); i++) {
                    final String imgFile = images.get(i);
                    Bitmap thumb = decodeCachedImage(imgFile, 200);
                    if (thumb != null) {
                        View itemView = inflater.inflate(R.layout.item_sent_image, holder.sentImagesContainer, false);
                        ViewGroup.LayoutParams lp = itemView.getLayoutParams();
                        if (lp != null) {
                            lp.width = thumbSize;
                            lp.height = thumbSize;
                            itemView.setLayoutParams(lp);
                        }
                        ImageView iv = (ImageView) itemView.findViewById(R.id.sent_image_thumb);
                        ProgressBar pb = (ProgressBar) itemView.findViewById(R.id.sent_image_loading);
                        TextView badge = (TextView) itemView.findViewById(R.id.sent_image_badge);

                        iv.setImageBitmap(thumb);
                        itemView.setOnClickListener(new View.OnClickListener() {
                            public void onClick(View view) {
                                showGeneratedImage(imgFile);
                            }
                        });

                        if (isSending) {
                            if (pb != null) pb.setVisibility(View.VISIBLE);
                            if (badge != null) badge.setVisibility(View.GONE);
                        } else if (isError) {
                            if (pb != null) pb.setVisibility(View.GONE);
                            if (badge != null) {
                                badge.setVisibility(View.VISIBLE);
                                badge.setBackgroundResource(R.drawable.sent_status_error_bg);
                                badge.setText("!");
                                badge.setContentDescription(context.getString(R.string.send_failed));
                            }
                        } else {
                            if (pb != null) pb.setVisibility(View.GONE);
                            if (badge != null) {
                                badge.setVisibility(View.VISIBLE);
                                badge.setBackgroundResource(R.drawable.sent_status_delivered_bg);
                                badge.setText("✓");
                                badge.setContentDescription(context.getString(R.string.images_delivered));
                            }
                        }

                        holder.sentImagesContainer.addView(itemView);
                    }
                }
            } else {
                holder.sentImagesContainer.setVisibility(View.GONE);
                holder.sentImagesContainer.removeAllViews();
            }
        }

        String content = message.getContent();
        if (content != null && content.length() > 0) {
            holder.messageText.setVisibility(View.VISIBLE);
            holder.messageText.setText(content);
        } else if (images != null && !images.isEmpty()) {
            holder.messageText.setVisibility(View.GONE);
        } else {
            holder.messageText.setVisibility(View.VISIBLE);
            holder.messageText.setText("");
        }

        return convertView;
    }

    private View getReceivedView(int position, View convertView, ViewGroup parent, final Message message) {
        final ReceivedViewHolder holder;

        if (convertView == null) {
            convertView = LayoutInflater.from(getContext())
                    .inflate(R.layout.message_received, parent, false);

            holder = new ReceivedViewHolder();
            holder.messageText = (TextView) convertView.findViewById(R.id.message_text);
            holder.mathContainer = (FrameLayout) convertView.findViewById(R.id.message_math_container);
            holder.generatedImage = (ImageView) convertView.findViewById(R.id.generated_image);
            holder.llm = (TextView) convertView.findViewById(R.id.llm);
            holder.thinkingLayout = (LinearLayout) convertView.findViewById(R.id.thinkingLayout);
            holder.thinkingHeader = (LinearLayout) convertView.findViewById(R.id.thinkingHeader);
            holder.thinkingTitle = (TextView) convertView.findViewById(R.id.thinkingTitle);
            holder.thinkingChevron = (TextView) convertView.findViewById(R.id.thinkingChevron);
            holder.thinkingProcess = (TextView) convertView.findViewById(R.id.thinkingProcess);
            holder.searchLayout = (LinearLayout) convertView.findViewById(R.id.searchLayout);
            holder.searchResultsCount = (TextView) convertView.findViewById(R.id.searchResultsCount);
            holder.searchQueries = (TextView) convertView.findViewById(R.id.searchQueries);
            holder.readingLayout = (LinearLayout) convertView.findViewById(R.id.readingLayout);
            holder.readingUrls = (TextView) convertView.findViewById(R.id.readingUrls);
            holder.mcpLayout = (LinearLayout) convertView.findViewById(R.id.mcpToolsLayout);
            holder.mcpActions = (TextView) convertView.findViewById(R.id.mcpToolActions);
            holder.response = convertView.findViewById(R.id.response);
            convertView.setTag(holder);
        } else {
            holder = (ReceivedViewHolder) convertView.getTag();
        }

        boolean watchMode = isWatchMode();
        int outerPad = WatchUiHelper.dp(context, watchMode ? 4 : 6);
        convertView.setPadding(outerPad, outerPad, outerPad, outerPad);
        holder.messageText.setTextSize(watchMode ? 13f : 14f);
        holder.llm.setTextSize(watchMode ? 11f : 12f);
        holder.thinkingProcess.setTextSize(watchMode ? 11f : 12f);

        String thinkingRaw = message.getThinkingRaw();
        String displayRaw = message.getDisplayRaw();
        final boolean isGenerating = message.getChatId() != null &&
                message.getGenerationId() != null &&
                ChatProcessingService.isGenerationActive(
                        message.getChatId(), message.getGenerationId());

        // Collapsible Claude-style Thinking Box
        if (thinkingRaw != null && thinkingRaw.length() != 0) {
            holder.thinkingLayout.setVisibility(View.VISIBLE);
            final String msgKey = message.getMessageId();
            final boolean autoCollapse = isAutoCollapseThinking();
            boolean expanded = isThinkingExpanded(msgKey, isGenerating, autoCollapse);

            if (holder.thinkingTitle != null) {
                if (isGenerating) {
                    holder.thinkingTitle.setText(R.string.thinking_running);
                } else if (message.getThinkingDurationMs() > 0L) {
                    holder.thinkingTitle.setText(context.getString(R.string.thinking_duration,
                            StatsManager.formatDuration(message.getThinkingDurationMs())));
                } else {
                    holder.thinkingTitle.setText(R.string.thinking_title);
                }
            }
            if (holder.thinkingChevron != null) {
                holder.thinkingChevron.setText(expanded ? "▾" : "▸");
            }
            holder.thinkingProcess.setVisibility(expanded ? View.VISIBLE : View.GONE);
            if (expanded) {
                holder.thinkingProcess.setMovementMethod(LinkMovementMethod.getInstance());
                holder.thinkingProcess.setText(
                        message.getParsedThinkContent(context, isGenerating));
            }
            if (holder.thinkingHeader != null) {
                holder.thinkingHeader.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        boolean currentlyExpanded = holder.thinkingProcess.getVisibility() == View.VISIBLE;
                        boolean nextExpanded = !currentlyExpanded;
                        if (nextExpanded) {
                            expandedThinkingIds.add(msgKey);
                            collapsedThinkingIds.remove(msgKey);
                            holder.thinkingProcess.setMovementMethod(LinkMovementMethod.getInstance());
                            holder.thinkingProcess.setText(
                                    message.getParsedThinkContent(context, isGenerating));
                            holder.thinkingProcess.setVisibility(View.VISIBLE);
                        } else {
                            collapsedThinkingIds.add(msgKey);
                            expandedThinkingIds.remove(msgKey);
                            holder.thinkingProcess.setVisibility(View.GONE);
                        }
                        if (holder.thinkingChevron != null) {
                            holder.thinkingChevron.setText(nextExpanded ? "▾" : "▸");
                        }
                    }
                });
            }
        } else {
            holder.thinkingLayout.setVisibility(View.GONE);
        }

        // Search Box
        JSONArray toolCalls = message.getToolCalls();
        List<String> toolActions = new ArrayList<String>();
        List<String> readingActions = new ArrayList<String>();
        List<String> mcpActions = new ArrayList<String>();
        if (toolCalls != null) {
            for (int i = 0; i < toolCalls.size(); i++) {
                try {
                    JSONObject tc = toolCalls.getObject(i);
                    JSONObject fn = tc.getObject("function");
                    if (fn != null) {
                        String name = fn.getString("name");
                        String argsStr = fn.getString("arguments");
                        JSONObject args = JSON.getObject(argsStr);
                        if ("web_search".equals(name)) {
                            try {
                                toolActions.add(args.getString("query"));
                            } catch (JSONException e) { e.printStackTrace(); }
                        } else if ("web_fetch".equals(name)) {
                            try {
                                readingActions.add(args.getString("url"));
                            } catch (JSONException e) { e.printStackTrace(); }
                        } else if (name != null && name.startsWith("mcp_")) {
                            String shownArgs = argsStr == null ? "{}" : argsStr;
                            if (shownArgs.length() > 240) {
                                shownArgs = shownArgs.substring(0, 240) + "…";
                            }
                            mcpActions.add(name.substring(4) + " " + shownArgs);
                        }
                    }
                } catch (Exception ignored) {}
            }
        }

        if (!toolActions.isEmpty()) {
            holder.searchLayout.setVisibility(View.VISIBLE);
            StringBuilder actionText = new StringBuilder();
            for (int i = 0; i < toolActions.size(); i++) {
                if (i > 0) actionText.append("\n");
                actionText.append("• ").append(toolActions.get(i));
            }
            holder.searchQueries.setText(actionText.toString());

            int resultCount = message.getSearchResultCount();
            if (resultCount > 0) {
                holder.searchResultsCount.setVisibility(View.VISIBLE);
                holder.searchResultsCount.setText(context.getResources().getQuantityString(R.plurals.results, resultCount, resultCount));
            } else {
                holder.searchResultsCount.setVisibility(View.GONE);
            }
        } else {
            holder.searchLayout.setVisibility(View.GONE);
        }

        // Reading sources Box
        if (!readingActions.isEmpty()) {
            holder.readingLayout.setVisibility(View.VISIBLE);
            StringBuilder readingText = new StringBuilder();
            for (int i = 0; i < readingActions.size(); i++) {
                if (i > 0) readingText.append("\n");
                readingText.append("• ").append(readingActions.get(i));
            }
            holder.readingUrls.setText(readingText.toString());
        } else {
            holder.readingLayout.setVisibility(View.GONE);
        }

        if (!mcpActions.isEmpty()) {
            holder.mcpLayout.setVisibility(View.VISIBLE);
            StringBuilder mcpText = new StringBuilder();
            for (int i = 0; i < mcpActions.size(); i++) {
                if (i > 0) mcpText.append("\n");
                mcpText.append("• ").append(mcpActions.get(i));
            }
            holder.mcpActions.setText(mcpText.toString());
        } else {
            holder.mcpLayout.setVisibility(View.GONE);
        }

        // Response Box header (model + latency/tokens)
        holder.llm.setText(formatLlmHeader(message, isGenerating));

        String outputImage = message.getOutputImage();
        if (outputImage != null && outputImage.length() > 0) {
            Bitmap generatedBitmap = decodeCachedImage(outputImage, watchMode ? 512 : 1024);
            if (generatedBitmap != null) {
                holder.generatedImage.setImageBitmap(generatedBitmap);
                holder.generatedImage.setVisibility(View.VISIBLE);
                holder.generatedImage.setTag(outputImage);
                holder.generatedImage.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        Object tag = view.getTag();
                        if (tag instanceof String) showGeneratedImage((String) tag);
                    }
                });
            } else {
                holder.generatedImage.setImageBitmap(null);
                holder.generatedImage.setVisibility(View.GONE);
            }
        } else {
            holder.generatedImage.setImageBitmap(null);
            holder.generatedImage.setVisibility(View.GONE);
            holder.generatedImage.setTag(null);
            holder.generatedImage.setOnClickListener(null);
        }

        if (displayRaw != null && displayRaw.length() != 0) {
            holder.response.setVisibility(View.VISIBLE);
            // Lazy MathMarkdownView instantiation avoids allocating WebViews on watch RAM
            // unless the completed message actually uses delimited LaTeX.
            if (!isGenerating && MathMarkdownView.canRender(displayRaw) && holder.mathContainer != null) {
                holder.messageText.setVisibility(View.GONE);
                holder.mathContainer.setVisibility(View.VISIBLE);
                final MathMarkdownView mathView = getOrCreateMathView(holder);
                final String mathRaw = displayRaw;
                final Message boundMessage = message;
                mathView.setRenderErrorListener(new MathMarkdownView.RenderErrorListener() {
                    @Override
                    public void onRenderError() {
                        if (mathRaw.equals(mathView.getMarkdown())) {
                            holder.mathContainer.setVisibility(View.GONE);
                            holder.messageText.setVisibility(View.VISIBLE);
                            holder.messageText.setMovementMethod(LinkMovementMethod.getInstance());
                            holder.messageText.setText(
                                    boundMessage.getParsedDisplayContent(context, false));
                        }
                    }
                });
                mathView.setMarkdown(displayRaw);
            } else {
                if (holder.mathMarkdown != null) {
                    holder.mathMarkdown.setRenderErrorListener(null);
                }
                if (holder.mathContainer != null) {
                    holder.mathContainer.setVisibility(View.GONE);
                }
                holder.messageText.setVisibility(View.VISIBLE);
                holder.messageText.setMovementMethod(LinkMovementMethod.getInstance());
                holder.messageText.setText(
                        message.getParsedDisplayContent(context, isGenerating));
            }
        } else {
            if (holder.mathMarkdown != null) {
                holder.mathMarkdown.setRenderErrorListener(null);
            }
            if (holder.mathContainer != null) {
                holder.mathContainer.setVisibility(View.GONE);
            }
            holder.response.setVisibility(holder.generatedImage.getVisibility() == View.VISIBLE ? View.VISIBLE : View.GONE);
            holder.messageText.setVisibility(View.VISIBLE);
            holder.messageText.setText("");
        }

        return convertView;
    }

    private MathMarkdownView getOrCreateMathView(ReceivedViewHolder holder) {
        if (holder.mathMarkdown == null) {
            holder.mathMarkdown = new MathMarkdownView(context);
            holder.mathContainer.addView(holder.mathMarkdown, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.FILL_PARENT, 1));
        }
        return holder.mathMarkdown;
    }

    private boolean isThinkingExpanded(String msgKey, boolean isGenerating, boolean autoCollapse) {
        if (isGenerating) {
            return !collapsedThinkingIds.contains(msgKey);
        }
        if (autoCollapse) {
            return expandedThinkingIds.contains(msgKey);
        }
        return !collapsedThinkingIds.contains(msgKey);
    }

    private boolean isWatchMode() {
        try {
            return WatchUiHelper.isWatchMode(context,
                    ConfigManager.getInstance(context).getWatchMode());
        } catch (Exception ignored) {
            return false;
        }
    }

    private boolean isAutoCollapseThinking() {
        try {
            return ConfigManager.getInstance(context).isAutoCollapseThinking();
        } catch (Exception ignored) {
            return true;
        }
    }

    private static String formatLlmHeader(Message message, boolean isGenerating) {
        String name = message.getLlm() == null ? "" : message.getLlm();
        if (isGenerating || message.isError()) return name;
        StringBuilder sb = new StringBuilder(name);
        if (message.getLatencyMs() > 0L) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(StatsManager.formatDuration(message.getLatencyMs()));
        }
        int outTokens = message.getCompletionTokens() + message.getThoughtTokens();
        if (outTokens > 0) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(outTokens).append(" tok");
        }
        return sb.toString();
    }

    private static class SentViewHolder {
        TextView messageText;
        LinearLayout sentImagesContainer;
    }

    private static class ReceivedViewHolder {
        TextView messageText;
        FrameLayout mathContainer;
        MathMarkdownView mathMarkdown;
        ImageView generatedImage;
        TextView llm;
        LinearLayout thinkingLayout;
        LinearLayout thinkingHeader;
        TextView thinkingTitle;
        TextView thinkingChevron;
        TextView thinkingProcess;
        LinearLayout searchLayout;
        TextView searchResultsCount;
        TextView searchQueries;
        LinearLayout readingLayout;
        TextView readingUrls;
        LinearLayout mcpLayout;
        TextView mcpActions;
        View response;
    }

    private Bitmap decodeCachedImage(String fileName, int maxDimension) {
        if (fileName == null) return null;
        String cacheKey = fileName + ":" + maxDimension;
        synchronized (thumbCache) {
            Bitmap cached = thumbCache.get(cacheKey);
            if (cached != null && !cached.isRecycled()) {
                return cached;
            }
        }
        Bitmap decoded = decodeGeneratedImage(fileName, maxDimension);
        if (decoded != null) {
            synchronized (thumbCache) {
                thumbCache.put(cacheKey, decoded);
            }
        }
        return decoded;
    }

    private Bitmap decodeGeneratedImage(String fileName, int maxDimension) {
        FileInputStream input = null;
        try {
            input = context.openFileInput(fileName);
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeStream(input, null, options);
            input.close();
            input = null;

            int sample = 1;
            while ((options.outWidth / sample) > maxDimension ||
                    (options.outHeight / sample) > maxDimension) {
                sample *= 2;
            }
            options.inJustDecodeBounds = false;
            options.inSampleSize = sample;
            input = context.openFileInput(fileName);
            return BitmapFactory.decodeStream(input, null, options);
        } catch (Exception ignored) {
            return null;
        } catch (OutOfMemoryError ignored) {
            return null;
        } finally {
            if (input != null) {
                try { input.close(); } catch (IOException ignored) {}
            }
        }
    }

    private void showGeneratedImage(String fileName) {
        Bitmap image = decodeGeneratedImage(fileName, 1600);
        if (image == null) return;
        ImageView view = new ImageView(context);
        view.setImageBitmap(image);
        view.setAdjustViewBounds(true);
        new AlertDialog.Builder(context)
                .setTitle(R.string.gemini_generated_image)
                .setView(view)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private boolean isMessageSending(Message message) {
        if (message == null) return false;
        String chatId = message.getChatId();
        String genId = message.getGenerationId();
        if (chatId != null && genId != null) {
            if (ChatProcessingService.isGenerationActive(chatId, genId)) {
                return true;
            }
        }
        if (context instanceof MainActivity) {
            return ((MainActivity) context).isMessageSending(message);
        }
        return false;
    }
}
