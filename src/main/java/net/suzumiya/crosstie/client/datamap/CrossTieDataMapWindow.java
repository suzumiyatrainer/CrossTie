package net.suzumiya.crosstie.client.datamap;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.Minecraft;
import net.suzumiya.crosstie.client.ui.CrossTieUiTheme;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.SwingConstants;
import javax.swing.Timer;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * CrossTie D-8: 最前面固定（Always-on-Top）・リサイズ対応・複数ウィンドウ対応の
 * ダークテーマ（{@code #28BAA5} 青緑 ＋ {@code #BFE4EB} 薄水色）リアルタイム DataMap 監視＆直接操作ウィンドウ。
 */
@SideOnly(Side.CLIENT)
public final class CrossTieDataMapWindow extends JFrame {

    private static final long HIGHLIGHT_DURATION_MS = 1600L;
    private static final int FILTER_ALL = 0;
    private static final int FILTER_CHANGED = 1;
    private static final int FILTER_PINNED = 2;

    private final CrossTieDataMapSession.WindowBinding binding;
    private final Font fontRegular;
    private final Font fontBold;
    private final Font fontSmall;

    private final JLabel titleLabel;
    private final JToggleButton alwaysOnTopBtn;
    private final JToggleButton pauseBtn;
    private final JPanel formationBar;
    private final JComboBox<CrossTieDataMapSession.FormationCarInfo> formationCombo;
    private final JCheckBox applyFormationCheck;

    private final JTextField searchField;
    private final JComboBox<String> filterCombo;
    private final JPanel listContainer;
    private final JLabel statusLabel;

    private final Map<String, RowWidget> rowWidgets = new LinkedHashMap<String, RowWidget>();
    private final Map<String, String> lastKnownValues = new HashMap<String, String>();
    private final Map<String, Long> changedUntilMs = new HashMap<String, Long>();
    private final Set<String> pinnedKeys = new HashSet<String>();

    private CrossTieDataMapSession.WindowSnapshot latestSnapshot;
    private boolean updatingFormationCombo = false;
    private boolean paused = false;
    private final Timer highlightClearTimer;

    public CrossTieDataMapWindow(CrossTieDataMapSession.WindowBinding binding,
            CrossTieDataMapSession.WindowSnapshot initialSnapshot, int cascadeIndex) {
        this.binding = binding;
        this.latestSnapshot = initialSnapshot;

        this.fontRegular = CrossTieUiTheme.createUiFont(Font.PLAIN, 13);
        this.fontBold = CrossTieUiTheme.createUiFont(Font.BOLD, 13);
        this.fontSmall = CrossTieUiTheme.createUiFont(Font.PLAIN, 11);

        setTitle("CrossTie DataMap - " + initialSnapshot.targetTitle);
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setResizable(true);
        setMinimumSize(new Dimension(440, 320));
        setAlwaysOnTop(true);

        JPanel root = new JPanel(new BorderLayout(0, 0));
        root.setBackground(CrossTieUiTheme.BG_DARK);
        setContentPane(root);

        // ---- 上部ヘッダー領域 ---- //
        JPanel topWrapper = new JPanel();
        topWrapper.setLayout(new BoxLayout(topWrapper, BoxLayout.Y_AXIS));
        topWrapper.setBackground(CrossTieUiTheme.BG_PANEL);
        topWrapper.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, CrossTieUiTheme.BORDER));

        // 1段目: タイトル + 最前面/一時停止トグル
        JPanel headerRow = new JPanel(new BorderLayout(8, 0));
        headerRow.setBackground(CrossTieUiTheme.BG_PANEL);
        headerRow.setBorder(new EmptyBorder(8, 10, 6, 10));

        titleLabel = new JLabel(initialSnapshot.targetTitle);
        titleLabel.setFont(CrossTieUiTheme.createUiFont(Font.BOLD, 14));
        titleLabel.setForeground(CrossTieUiTheme.ACCENT_SECONDARY);
        headerRow.add(titleLabel, BorderLayout.CENTER);

        JPanel headerBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        headerBtns.setOpaque(false);

        alwaysOnTopBtn = createToggleButton("最前面", true);
        alwaysOnTopBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                boolean on = alwaysOnTopBtn.isSelected();
                setAlwaysOnTop(on);
                styleToggle(alwaysOnTopBtn, on);
                saveWindowPrefs();
            }
        });
        headerBtns.add(alwaysOnTopBtn);

        pauseBtn = createToggleButton("一時停止", false);
        pauseBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                paused = pauseBtn.isSelected();
                styleToggle(pauseBtn, paused);
                updateStatusBar();
            }
        });
        headerBtns.add(pauseBtn);
        headerRow.add(headerBtns, BorderLayout.EAST);
        topWrapper.add(headerRow);

        // 2段目: 編成バー（列車対象時のみ表示）
        formationBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        formationBar.setBackground(CrossTieUiTheme.BG_ELEVATED);
        formationBar.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, CrossTieUiTheme.BORDER));

        JLabel carLabel = new JLabel("号車:");
        carLabel.setFont(fontSmall);
        carLabel.setForeground(CrossTieUiTheme.TEXT_MUTED);
        formationBar.add(carLabel);

        formationCombo = new JComboBox<CrossTieDataMapSession.FormationCarInfo>();
        styleComboBox(formationCombo);
        formationCombo.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (updatingFormationCombo) {
                    return;
                }
                Object sel = formationCombo.getSelectedItem();
                if (sel instanceof CrossTieDataMapSession.FormationCarInfo) {
                    final CrossTieDataMapSession.FormationCarInfo info = (CrossTieDataMapSession.FormationCarInfo) sel;
                    binding.enqueueAction(new Runnable() {
                        @Override
                        public void run() {
                            CrossTieDataMapSession.INSTANCE.switchFormationCarOnMcThread(binding, info.train);
                        }
                    });
                }
            }
        });
        formationBar.add(formationCombo);

        applyFormationCheck = new JCheckBox("編成全体へ適用");
        applyFormationCheck.setFont(fontSmall);
        applyFormationCheck.setForeground(CrossTieUiTheme.ACCENT_SECONDARY);
        applyFormationCheck.setOpaque(false);
        applyFormationCheck.setFocusPainted(false);
        formationBar.add(applyFormationCheck);

        topWrapper.add(formationBar);

        // 3段目: 検索・フィルタ・追加・コピー
        JPanel toolBar = new JPanel(new GridBagLayout());
        toolBar.setBackground(CrossTieUiTheme.BG_PANEL);
        toolBar.setBorder(new CompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, CrossTieUiTheme.BORDER),
                new EmptyBorder(6, 10, 6, 10)));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridy = 0;
        gbc.insets = new Insets(0, 0, 0, 6);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        searchField = createTextField("");
        searchField.setToolTipText("キー名・値・型で絞り込み");
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                rebuildVisibleRows();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                rebuildVisibleRows();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                rebuildVisibleRows();
            }
        });
        gbc.gridx = 0;
        gbc.weightx = 1.0;
        toolBar.add(searchField, gbc);

        filterCombo = new JComboBox<String>(new String[] { "すべて", "変化あり", "★ ピン" });
        styleComboBox(filterCombo);
        filterCombo.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                rebuildVisibleRows();
            }
        });
        gbc.gridx = 1;
        gbc.weightx = 0.0;
        toolBar.add(filterCombo, gbc);

        JButton addBtn = createAccentButton("+ 追加");
        addBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                openAddKeyDialog();
            }
        });
        gbc.gridx = 2;
        toolBar.add(addBtn, gbc);

        JButton copyBtn = createNeutralButton("コピー");
        copyBtn.setToolTipText("現在の DataMap 引数文字列をクリップボードへコピー");
        copyBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                copyArgToClipboard();
            }
        });
        gbc.gridx = 3;
        gbc.insets = new Insets(0, 0, 0, 0);
        toolBar.add(copyBtn, gbc);

        topWrapper.add(toolBar);
        root.add(topWrapper, BorderLayout.NORTH);

        // ---- 中央スクロールリスト ---- //
        listContainer = new JPanel();
        listContainer.setLayout(new BoxLayout(listContainer, BoxLayout.Y_AXIS));
        listContainer.setBackground(CrossTieUiTheme.BG_DARK);

        JScrollPane scrollPane = new JScrollPane(listContainer);
        scrollPane.setBorder(BorderFactory.createEmptyBorder());
        scrollPane.getViewport().setBackground(CrossTieUiTheme.BG_DARK);
        scrollPane.getVerticalScrollBar().setUnitIncrement(20);
        root.add(scrollPane, BorderLayout.CENTER);

        // ---- 下部ステータスバー ---- //
        JPanel statusBar = new JPanel(new BorderLayout());
        statusBar.setBackground(CrossTieUiTheme.BG_PANEL);
        statusBar.setBorder(new CompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, CrossTieUiTheme.BORDER),
                new EmptyBorder(4, 10, 4, 10)));

        statusLabel = new JLabel("準備完了");
        statusLabel.setFont(fontSmall);
        statusLabel.setForeground(CrossTieUiTheme.TEXT_MUTED);
        statusBar.add(statusLabel, BorderLayout.WEST);

        JLabel brandLabel = new JLabel("CrossTie DataMap");
        brandLabel.setFont(fontSmall);
        brandLabel.setForeground(CrossTieUiTheme.ACCENT_PRIMARY);
        statusBar.add(brandLabel, BorderLayout.EAST);

        root.add(statusBar, BorderLayout.SOUTH);

        // ウィンドウ位置・サイズ復元＋カスケードオフセット
        restoreWindowPrefs(cascadeIndex);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                saveWindowPrefs();
                cleanupOnClose();
            }

            @Override
            public void windowClosed(WindowEvent e) {
                cleanupOnClose();
            }
        });

        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                saveWindowPrefs();
            }

            @Override
            public void componentMoved(ComponentEvent e) {
                saveWindowPrefs();
            }
        });

        highlightClearTimer = new Timer(250, new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                refreshHighlightStates();
            }
        });
        highlightClearTimer.start();

        applySnapshot(initialSnapshot);
    }

    public void bringToFront() {
        if (getState() == ICONIFIED) {
            setState(NORMAL);
        }
        toFront();
        repaint();
    }

    public void disposeSilently() {
        cleanupOnClose();
        dispose();
    }

    private void cleanupOnClose() {
        highlightClearTimer.stop();
        binding.markDisposed();
    }

    public void applySnapshot(CrossTieDataMapSession.WindowSnapshot snapshot) {
        if (snapshot == null || paused) {
            return;
        }
        this.latestSnapshot = snapshot;

        setTitle("CrossTie DataMap - " + snapshot.targetTitle);
        titleLabel.setText(snapshot.targetTitle);

        // 編成バー更新
        boolean hasFormation = snapshot.formationCars != null && snapshot.formationCars.size() > 1;
        formationBar.setVisible(hasFormation);
        if (hasFormation) {
            updatingFormationCombo = true;
            try {
                DefaultComboBoxModel<CrossTieDataMapSession.FormationCarInfo> model = new DefaultComboBoxModel<CrossTieDataMapSession.FormationCarInfo>();
                for (int i = 0; i < snapshot.formationCars.size(); i++) {
                    model.addElement(snapshot.formationCars.get(i));
                }
                formationCombo.setModel(model);
                if (snapshot.selectedCarIndex >= 0 && snapshot.selectedCarIndex < model.getSize()) {
                    formationCombo.setSelectedIndex(snapshot.selectedCarIndex);
                }
            } finally {
                updatingFormationCombo = false;
            }
        }

        long now = System.currentTimeMillis();
        boolean structureChanged = false;
        Set<String> presentKeys = new HashSet<String>();

        for (int i = 0; i < snapshot.rows.size(); i++) {
            DataMapRowSnapshot row = snapshot.rows.get(i);
            presentKeys.add(row.key);

            String prev = lastKnownValues.get(row.key);
            if (prev != null && !prev.equals(row.valueString)) {
                changedUntilMs.put(row.key, now + HIGHLIGHT_DURATION_MS);
            }
            lastKnownValues.put(row.key, row.valueString);

            RowWidget widget = rowWidgets.get(row.key);
            if (widget == null || !widget.typeKey.equals(row.typeKey)) {
                widget = new RowWidget(row);
                rowWidgets.put(row.key, widget);
                structureChanged = true;
            } else {
                widget.updateFromSnapshot(row, snapshot.alive);
            }
        }

        // 消えたキーの除去
        List<String> removed = new ArrayList<String>();
        for (String k : rowWidgets.keySet()) {
            if (!presentKeys.contains(k)) {
                removed.add(k);
            }
        }
        if (!removed.isEmpty()) {
            for (int i = 0; i < removed.size(); i++) {
                rowWidgets.remove(removed.get(i));
                lastKnownValues.remove(removed.get(i));
                changedUntilMs.remove(removed.get(i));
            }
            structureChanged = true;
        }

        if (structureChanged || filterCombo.getSelectedIndex() == FILTER_CHANGED) {
            rebuildVisibleRows();
        } else {
            refreshHighlightStates();
        }
        updateStatusBar();
    }

    private void rebuildVisibleRows() {
        listContainer.removeAll();
        String query = searchField.getText() != null ? searchField.getText().trim().toLowerCase(Locale.ROOT) : "";
        int filterMode = filterCombo.getSelectedIndex();
        long now = System.currentTimeMillis();

        // ピン留めを先頭に並べる
        List<RowWidget> ordered = new ArrayList<RowWidget>();
        for (RowWidget w : rowWidgets.values()) {
            if (pinnedKeys.contains(w.key)) {
                ordered.add(w);
            }
        }
        for (RowWidget w : rowWidgets.values()) {
            if (!pinnedKeys.contains(w.key)) {
                ordered.add(w);
            }
        }

        int visibleIndex = 0;
        for (int i = 0; i < ordered.size(); i++) {
            RowWidget w = ordered.get(i);
            if (filterMode == FILTER_PINNED && !pinnedKeys.contains(w.key)) {
                continue;
            }
            if (filterMode == FILTER_CHANGED) {
                Long until = changedUntilMs.get(w.key);
                if (until == null || until.longValue() < now) {
                    continue;
                }
            }
            if (!query.isEmpty()) {
                boolean match = w.key.toLowerCase(Locale.ROOT).contains(query)
                        || w.typeKey.toLowerCase(Locale.ROOT).contains(query)
                        || w.currentValue.toLowerCase(Locale.ROOT).contains(query);
                if (!match) {
                    continue;
                }
            }
            w.applyRowBackground(visibleIndex, isHighlighted(w.key, now));
            listContainer.add(w.panel);
            visibleIndex++;
        }

        if (visibleIndex == 0) {
            JLabel empty = new JLabel("表示する DataMap エントリがありません", SwingConstants.CENTER);
            empty.setFont(fontRegular);
            empty.setForeground(CrossTieUiTheme.TEXT_MUTED);
            empty.setBorder(new EmptyBorder(24, 12, 24, 12));
            empty.setAlignmentX(Component.CENTER_ALIGNMENT);
            listContainer.add(empty);
        }

        listContainer.add(Box.createVerticalGlue());
        listContainer.revalidate();
        listContainer.repaint();
    }

    private void refreshHighlightStates() {
        long now = System.currentTimeMillis();
        int idx = 0;
        for (RowWidget w : rowWidgets.values()) {
            if (w.panel.getParent() == listContainer) {
                w.applyRowBackground(idx++, isHighlighted(w.key, now));
            }
        }
    }

    private boolean isHighlighted(String key, long now) {
        Long until = changedUntilMs.get(key);
        return until != null && until.longValue() >= now;
    }

    private void updateStatusBar() {
        if (latestSnapshot == null) {
            return;
        }
        String ts = new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date());
        if (!latestSnapshot.alive) {
            statusLabel.setForeground(CrossTieUiTheme.DANGER);
            statusLabel.setText("対象がアンロード/消滅しました (" + ts + ")");
        } else if (paused) {
            statusLabel.setForeground(CrossTieUiTheme.PIN_GOLD);
            statusLabel.setText("更新一時停止中 | エントリ数: " + rowWidgets.size());
        } else {
            statusLabel.setForeground(CrossTieUiTheme.TEXT_MUTED);
            statusLabel.setText("同期中 | エントリ数: " + rowWidgets.size() + " | 更新: " + ts);
        }
    }

    private void submitValue(final String key, final String typeKey, final String newValue) {
        final boolean toFormation = applyFormationCheck.isSelected() && formationBar.isVisible();
        binding.enqueueAction(new Runnable() {
            @Override
            public void run() {
                CrossTieDataMapSession.INSTANCE.applySetValueOnMcThread(binding, key, typeKey, newValue, toFormation);
            }
        });
    }

    private void submitRemove(final String key) {
        final boolean toFormation = applyFormationCheck.isSelected() && formationBar.isVisible();
        binding.enqueueAction(new Runnable() {
            @Override
            public void run() {
                CrossTieDataMapSession.INSTANCE.applyRemoveKeyOnMcThread(binding, key, toFormation);
            }
        });
    }

    private void copyArgToClipboard() {
        if (latestSnapshot == null) {
            return;
        }
        try {
            String arg = latestSnapshot.fullArgString != null ? latestSnapshot.fullArgString : "";
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(arg), null);
            statusLabel.setForeground(CrossTieUiTheme.ACCENT_PRIMARY);
            statusLabel.setText("DataMap 引数をクリップボードへコピーしました");
        } catch (Throwable ignored) {
        }
    }

    private void openAddKeyDialog() {
        final JDialog dlg = new JDialog(this, "DataMap キー追加", true);
        dlg.setAlwaysOnTop(isAlwaysOnTop());
        dlg.setResizable(false);

        JPanel content = new JPanel(new GridBagLayout());
        content.setBackground(CrossTieUiTheme.BG_PANEL);
        content.setBorder(new EmptyBorder(12, 14, 12, 14));
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 4, 4, 4);
        g.fill = GridBagConstraints.HORIZONTAL;

        final JTextField keyField = createTextField("");
        final JComboBox<String> typeCombo = new JComboBox<String>(
                new String[] { "Boolean", "Int", "Double", "String", "Hex", "Vec" });
        styleComboBox(typeCombo);
        final JTextField valField = createTextField("false");
        typeCombo.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                String t = String.valueOf(typeCombo.getSelectedItem());
                if ("Boolean".equals(t)) valField.setText("false");
                else if ("Int".equals(t)) valField.setText("0");
                else if ("Double".equals(t)) valField.setText("0.0");
                else if ("Hex".equals(t)) valField.setText("0xffffff");
                else if ("Vec".equals(t)) valField.setText("0.0,0.0,0.0");
                else valField.setText("");
            }
        });

        g.gridx = 0; g.gridy = 0; g.weightx = 0.0;
        content.add(createMutedLabel("Key:"), g);
        g.gridx = 1; g.weightx = 1.0;
        keyField.setPreferredSize(new Dimension(220, 26));
        content.add(keyField, g);

        g.gridx = 0; g.gridy = 1; g.weightx = 0.0;
        content.add(createMutedLabel("Type:"), g);
        g.gridx = 1; g.weightx = 1.0;
        content.add(typeCombo, g);

        g.gridx = 0; g.gridy = 2; g.weightx = 0.0;
        content.add(createMutedLabel("Value:"), g);
        g.gridx = 1; g.weightx = 1.0;
        content.add(valField, g);

        JPanel btnRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        btnRow.setOpaque(false);
        JButton okBtn = createAccentButton("追加");
        okBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                String k = keyField.getText() != null ? keyField.getText().trim() : "";
                if (k.isEmpty()) {
                    return;
                }
                String t = String.valueOf(typeCombo.getSelectedItem());
                String v = valField.getText() != null ? valField.getText().trim() : "";
                submitValue(k, t, v);
                dlg.dispose();
            }
        });
        JButton cancelBtn = createNeutralButton("キャンセル");
        cancelBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                dlg.dispose();
            }
        });
        btnRow.add(okBtn);
        btnRow.add(cancelBtn);

        g.gridx = 0; g.gridy = 3; g.gridwidth = 2;
        content.add(btnRow, g);

        dlg.setContentPane(content);
        dlg.pack();
        dlg.setLocationRelativeTo(this);
        dlg.setVisible(true);
    }

    // ---- 1 行ごとの直接操作ウィジェット ---- //

    private final class RowWidget {
        final String key;
        final String typeKey;
        final JPanel panel;
        final JButton pinBtn;
        final JButton deleteBtn;

        // 型別コントロール
        JToggleButton boolToggle;
        JTextField valueField;
        JComboBox<String> suggestionCombo;
        JButton minusBtn;
        JButton plusBtn;
        JButton applyBtn;

        String currentValue;
        boolean editing = false;

        RowWidget(DataMapRowSnapshot row) {
            this.key = row.key;
            this.typeKey = row.typeKey;
            this.currentValue = row.valueString;

            panel = new JPanel(new GridBagLayout());
            panel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
            panel.setBorder(new CompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, CrossTieUiTheme.BORDER),
                    new EmptyBorder(4, 8, 4, 8)));

            GridBagConstraints g = new GridBagConstraints();
            g.gridy = 0;
            g.insets = new Insets(0, 0, 0, 6);
            g.fill = GridBagConstraints.HORIZONTAL;

            // 1. ピンボタン
            pinBtn = new JButton(pinnedKeys.contains(key) ? "★" : "☆");
            pinBtn.setFont(fontRegular);
            pinBtn.setForeground(pinnedKeys.contains(key) ? CrossTieUiTheme.PIN_GOLD : CrossTieUiTheme.TEXT_MUTED);
            pinBtn.setOpaque(false);
            pinBtn.setContentAreaFilled(false);
            pinBtn.setBorder(new EmptyBorder(0, 2, 0, 2));
            pinBtn.setFocusPainted(false);
            pinBtn.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    if (pinnedKeys.contains(key)) {
                        pinnedKeys.remove(key);
                        pinBtn.setText("☆");
                        pinBtn.setForeground(CrossTieUiTheme.TEXT_MUTED);
                    } else {
                        pinnedKeys.add(key);
                        pinBtn.setText("★");
                        pinBtn.setForeground(CrossTieUiTheme.PIN_GOLD);
                    }
                    rebuildVisibleRows();
                }
            });
            g.gridx = 0; g.weightx = 0.0;
            panel.add(pinBtn, g);

            // 2. Key 名
            JLabel keyLabel = new JLabel(key);
            keyLabel.setFont(fontBold);
            keyLabel.setForeground(CrossTieUiTheme.TEXT_PRIMARY);
            keyLabel.setToolTipText(key);
            keyLabel.setPreferredSize(new Dimension(135, 24));
            g.gridx = 1; g.weightx = 0.35;
            panel.add(keyLabel, g);

            // 3. Type バッジ
            JLabel typeBadge = new JLabel(typeKey, SwingConstants.CENTER);
            typeBadge.setFont(fontSmall);
            typeBadge.setForeground(CrossTieUiTheme.ACCENT_SECONDARY);
            typeBadge.setOpaque(true);
            typeBadge.setBackground(CrossTieUiTheme.BG_ELEVATED);
            typeBadge.setBorder(new CompoundBorder(
                    new LineBorder(CrossTieUiTheme.BORDER, 1),
                    new EmptyBorder(1, 5, 1, 5)));
            typeBadge.setPreferredSize(new Dimension(56, 22));
            g.gridx = 2; g.weightx = 0.0;
            panel.add(typeBadge, g);

            // 4. 型別の直接操作領域
            JPanel editorPanel = buildEditorPanel(row);
            g.gridx = 3; g.weightx = 0.65;
            panel.add(editorPanel, g);

            // 5. 削除ボタン
            deleteBtn = new JButton("×");
            deleteBtn.setFont(fontBold);
            deleteBtn.setForeground(CrossTieUiTheme.TEXT_MUTED);
            deleteBtn.setBackground(CrossTieUiTheme.BG_ELEVATED);
            deleteBtn.setBorder(new EmptyBorder(2, 6, 2, 6));
            deleteBtn.setFocusPainted(false);
            deleteBtn.setToolTipText("このキーを削除");
            deleteBtn.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    submitRemove(key);
                }
            });
            g.gridx = 4; g.weightx = 0.0; g.insets = new Insets(0, 0, 0, 0);
            panel.add(deleteBtn, g);
        }

        private JPanel buildEditorPanel(DataMapRowSnapshot row) {
            JPanel p = new JPanel(new BorderLayout(4, 0));
            p.setOpaque(false);

            if ("Boolean".equals(typeKey)) {
                boolean val = Boolean.parseBoolean(row.valueString);
                boolToggle = new JToggleButton(val ? "ON (true)" : "OFF (false)", val);
                boolToggle.setFont(fontBold);
                boolToggle.setFocusPainted(false);
                styleBooleanToggle(boolToggle, val);
                boolToggle.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        boolean next = boolToggle.isSelected();
                        styleBooleanToggle(boolToggle, next);
                        boolToggle.setText(next ? "ON (true)" : "OFF (false)");
                        submitValue(key, typeKey, String.valueOf(next));
                    }
                });
                p.add(boolToggle, BorderLayout.CENTER);
            } else if ("Int".equals(typeKey) || "Double".equals(typeKey)) {
                final boolean isInt = "Int".equals(typeKey);
                minusBtn = createNeutralButton(isInt ? "-" : "-0.1");
                plusBtn = createNeutralButton(isInt ? "+" : "+0.1");
                valueField = createTextField(row.valueString);
                valueField.setHorizontalAlignment(SwingConstants.RIGHT);
                attachEditFocusListeners(valueField);

                minusBtn.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        boolean shift = (e.getModifiers() & ActionEvent.SHIFT_MASK) != 0;
                        stepNumeric(isInt, isInt ? (shift ? -10.0 : -1.0) : (shift ? -1.0 : -0.1));
                    }
                });
                plusBtn.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        boolean shift = (e.getModifiers() & ActionEvent.SHIFT_MASK) != 0;
                        stepNumeric(isInt, isInt ? (shift ? 10.0 : 1.0) : (shift ? 1.0 : 0.1));
                    }
                });
                valueField.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        editing = false;
                        submitValue(key, typeKey, valueField.getText().trim());
                    }
                });

                p.add(minusBtn, BorderLayout.WEST);
                p.add(valueField, BorderLayout.CENTER);
                p.add(plusBtn, BorderLayout.EAST);
            } else if (row.suggestions != null && row.suggestions.length > 0) {
                suggestionCombo = new JComboBox<String>(row.suggestions);
                suggestionCombo.setEditable(true);
                styleComboBox(suggestionCombo);
                suggestionCombo.setSelectedItem(row.valueString);
                suggestionCombo.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        if (!editing && suggestionCombo.getSelectedItem() != null) {
                            String v = String.valueOf(suggestionCombo.getSelectedItem());
                            if (!v.equals(currentValue)) {
                                submitValue(key, typeKey, v);
                            }
                        }
                    }
                });
                p.add(suggestionCombo, BorderLayout.CENTER);
            } else {
                valueField = createTextField(row.valueString);
                attachEditFocusListeners(valueField);
                valueField.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        editing = false;
                        submitValue(key, typeKey, valueField.getText());
                    }
                });
                applyBtn = createAccentButton("反映");
                applyBtn.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        editing = false;
                        submitValue(key, typeKey, valueField.getText());
                    }
                });
                p.add(valueField, BorderLayout.CENTER);
                p.add(applyBtn, BorderLayout.EAST);
            }
            return p;
        }

        private void attachEditFocusListeners(final JTextField field) {
            field.addFocusListener(new FocusAdapter() {
                @Override
                public void focusGained(FocusEvent e) {
                    editing = true;
                }

                @Override
                public void focusLost(FocusEvent e) {
                    editing = false;
                    String text = field.getText();
                    if (text != null && !text.equals(currentValue)) {
                        submitValue(key, typeKey, text.trim());
                    }
                }
            });
        }

        private void stepNumeric(boolean isInt, double delta) {
            try {
                if (isInt) {
                    int cur = Integer.parseInt(valueField.getText().trim());
                    int next = cur + (int) Math.round(delta);
                    valueField.setText(String.valueOf(next));
                    submitValue(key, typeKey, String.valueOf(next));
                } else {
                    double cur = Double.parseDouble(valueField.getText().trim());
                    double next = Math.round((cur + delta) * 1000.0D) / 1000.0D;
                    valueField.setText(String.valueOf(next));
                    submitValue(key, typeKey, String.valueOf(next));
                }
            } catch (NumberFormatException ignored) {
            }
        }

        void updateFromSnapshot(DataMapRowSnapshot row, boolean alive) {
            this.currentValue = row.valueString;
            deleteBtn.setEnabled(alive);

            if (boolToggle != null) {
                boolean val = Boolean.parseBoolean(row.valueString);
                boolToggle.setEnabled(alive);
                if (boolToggle.isSelected() != val) {
                    boolToggle.setSelected(val);
                    boolToggle.setText(val ? "ON (true)" : "OFF (false)");
                    styleBooleanToggle(boolToggle, val);
                }
            }
            if (valueField != null) {
                valueField.setEnabled(alive);
                if (minusBtn != null) minusBtn.setEnabled(alive);
                if (plusBtn != null) plusBtn.setEnabled(alive);
                if (applyBtn != null) applyBtn.setEnabled(alive);
                if (!editing && !row.valueString.equals(valueField.getText())) {
                    valueField.setText(row.valueString);
                }
            }
            if (suggestionCombo != null) {
                suggestionCombo.setEnabled(alive);
                if (!editing && !row.valueString.equals(String.valueOf(suggestionCombo.getSelectedItem()))) {
                    editing = true;
                    try {
                        suggestionCombo.setSelectedItem(row.valueString);
                    } finally {
                        editing = false;
                    }
                }
            }
        }

        void applyRowBackground(int visibleIndex, boolean highlighted) {
            Color bg = highlighted
                    ? CrossTieUiTheme.BG_ROW_CHANGED
                    : ((visibleIndex % 2 == 0) ? CrossTieUiTheme.BG_DARK : CrossTieUiTheme.BG_ROW_ALT);
            panel.setBackground(bg);
        }
    }

    // ---- 共通ダークテーマ部品ファクトリ ---- //

    private JLabel createMutedLabel(String text) {
        JLabel l = new JLabel(text);
        l.setFont(fontRegular);
        l.setForeground(CrossTieUiTheme.TEXT_MUTED);
        return l;
    }

    private JTextField createTextField(String initial) {
        JTextField tf = new JTextField(initial);
        tf.setFont(fontRegular);
        tf.setBackground(CrossTieUiTheme.BG_INPUT);
        tf.setForeground(CrossTieUiTheme.TEXT_PRIMARY);
        tf.setCaretColor(CrossTieUiTheme.ACCENT_SECONDARY);
        tf.setBorder(new CompoundBorder(
                new LineBorder(CrossTieUiTheme.BORDER, 1),
                new EmptyBorder(3, 6, 3, 6)));
        return tf;
    }

    private JButton createAccentButton(String text) {
        JButton b = new JButton(text);
        b.setFont(fontBold);
        b.setBackground(CrossTieUiTheme.ACCENT_PRIMARY);
        b.setForeground(CrossTieUiTheme.TEXT_ON_ACCENT);
        b.setFocusPainted(false);
        b.setBorder(new EmptyBorder(4, 10, 4, 10));
        return b;
    }

    private JButton createNeutralButton(String text) {
        JButton b = new JButton(text);
        b.setFont(fontRegular);
        b.setBackground(CrossTieUiTheme.BG_ELEVATED);
        b.setForeground(CrossTieUiTheme.TEXT_PRIMARY);
        b.setFocusPainted(false);
        b.setBorder(new CompoundBorder(
                new LineBorder(CrossTieUiTheme.BORDER, 1),
                new EmptyBorder(3, 8, 3, 8)));
        return b;
    }

    private JToggleButton createToggleButton(String text, boolean selected) {
        JToggleButton tb = new JToggleButton(text, selected);
        tb.setFont(fontSmall);
        tb.setFocusPainted(false);
        styleToggle(tb, selected);
        return tb;
    }

    private void styleToggle(JToggleButton tb, boolean selected) {
        if (selected) {
            tb.setBackground(CrossTieUiTheme.ACCENT_PRIMARY);
            tb.setForeground(CrossTieUiTheme.TEXT_ON_ACCENT);
            tb.setBorder(new CompoundBorder(
                    new LineBorder(CrossTieUiTheme.ACCENT_SECONDARY, 1),
                    new EmptyBorder(3, 8, 3, 8)));
        } else {
            tb.setBackground(CrossTieUiTheme.BG_ELEVATED);
            tb.setForeground(CrossTieUiTheme.TEXT_MUTED);
            tb.setBorder(new CompoundBorder(
                    new LineBorder(CrossTieUiTheme.BORDER, 1),
                    new EmptyBorder(3, 8, 3, 8)));
        }
    }

    private void styleBooleanToggle(JToggleButton tb, boolean val) {
        if (val) {
            tb.setBackground(CrossTieUiTheme.ACCENT_PRIMARY);
            tb.setForeground(CrossTieUiTheme.TEXT_ON_ACCENT);
            tb.setBorder(new CompoundBorder(
                    new LineBorder(CrossTieUiTheme.ACCENT_SECONDARY, 1),
                    new EmptyBorder(3, 10, 3, 10)));
        } else {
            tb.setBackground(CrossTieUiTheme.BG_ELEVATED);
            tb.setForeground(CrossTieUiTheme.TEXT_MUTED);
            tb.setBorder(new CompoundBorder(
                    new LineBorder(CrossTieUiTheme.BORDER, 1),
                    new EmptyBorder(3, 10, 3, 10)));
        }
    }

    private void styleComboBox(JComboBox<?> cb) {
        cb.setFont(fontSmall);
        cb.setBackground(CrossTieUiTheme.BG_ELEVATED);
        cb.setForeground(CrossTieUiTheme.TEXT_PRIMARY);
    }

    // ---- ウィンドウ位置・サイズ永続化 ---- //

    private static File getPrefsFile() {
        Minecraft mc = Minecraft.getMinecraft();
        File root = (mc != null && mc.mcDataDir != null) ? mc.mcDataDir : new File(".");
        return new File(new File(new File(root, "config"), "CrossTie"), "datamap_window.properties");
    }

    private void restoreWindowPrefs(int cascadeIndex) {
        int x = 48;
        int y = 48;
        int w = 560;
        int h = 620;
        boolean onTop = true;
        File file = getPrefsFile();
        if (file.isFile()) {
            Properties props = new Properties();
            try (FileInputStream fis = new FileInputStream(file)) {
                props.load(fis);
                x = parseIntOr(props.getProperty("x"), x);
                y = parseIntOr(props.getProperty("y"), y);
                w = Math.max(440, parseIntOr(props.getProperty("w"), w));
                h = Math.max(320, parseIntOr(props.getProperty("h"), h));
                onTop = Boolean.parseBoolean(props.getProperty("alwaysOnTop", "true"));
            } catch (Throwable ignored) {
            }
        }
        int offset = (cascadeIndex % 6) * 28;
        setBounds(x + offset, y + offset, w, h);
        setAlwaysOnTop(onTop);
        alwaysOnTopBtn.setSelected(onTop);
        styleToggle(alwaysOnTopBtn, onTop);
    }

    private void saveWindowPrefs() {
        try {
            File file = getPrefsFile();
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            Properties props = new Properties();
            props.setProperty("x", String.valueOf(getX()));
            props.setProperty("y", String.valueOf(getY()));
            props.setProperty("w", String.valueOf(getWidth()));
            props.setProperty("h", String.valueOf(getHeight()));
            props.setProperty("alwaysOnTop", String.valueOf(isAlwaysOnTop()));
            try (FileOutputStream fos = new FileOutputStream(file)) {
                props.store(fos, "CrossTie DataMap Window Preferences");
            }
        } catch (Throwable ignored) {
        }
    }

    private static int parseIntOr(String s, int def) {
        if (s == null) return def;
        try {
            return Integer.parseInt(s.trim());
        } catch (Throwable ignored) {
            return def;
        }
    }
}
