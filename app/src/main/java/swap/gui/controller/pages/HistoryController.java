package swap.gui.controller.pages;

import de.jensd.fx.glyphs.fontawesome.FontAwesomeIconView;
import javafx.animation.PauseTransition;
import javafx.beans.binding.Bindings;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.chart.PieChart;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.util.Duration;
import org.json.JSONObject;
import swap.gui.GUISwap;
import swap.gui.controller.BaseController;
import swap.gui.controller.MainController;
import swap.helper.HelperProperties;
import swap.helper.HelperRawJsonDb;
import swap.helper.HelperSwapsDb;
import swap.model.LogType;
import swap.model.SwapData;
import swap.model.request.GetHistoryRequest;
import swap.model.request.ResumeRequest;
import swap.model.response.GetHistoryResponse;
import swap.wallet.SwapsWallet;
import com.samourai.wallet.hd.AddressType;
import com.samourai.whirlpool.client.wallet.beans.WhirlpoolAccount;

import java.net.URL;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.concurrent.atomic.AtomicLong;

public class HistoryController extends BaseController {
    public final ObservableList<SwapData> historyObservableList = FXCollections.synchronizedObservableList(FXCollections.observableArrayList());
    /** What the Swap History table and its donut show: every swap, or only one seller's (click a seller's name). */
    private final javafx.collections.transformation.FilteredList<SwapData> historyShown = new javafx.collections.transformation.FilteredList<>(historyObservableList);
    @FXML
    public Label historyFilterText;
    @FXML
    public javafx.scene.control.Hyperlink historyShowAll;
    private final ObservableList<SwapData> asbHistoryObservableList = FXCollections.synchronizedObservableList(FXCollections.observableArrayList());
    /** BTC received and XMR sent per ASB swap, from the earnings record (swaps it never saw have none). */
    private volatile java.util.Map<String, swap.helper.AsbEarnings.Entry> asbAmounts = java.util.Map.of();
    private final ObservableList<PieChart.Data> swapsPieChartData = FXCollections.synchronizedObservableList(FXCollections.observableArrayList());
    private final ObservableList<PieChart.Data> asbPieChartData = FXCollections.synchronizedObservableList(FXCollections.observableArrayList());
    @FXML
    public GridPane historyPane;
    @FXML
    public HBox historyHBox;
    @FXML
    public TableView<SwapData> historyTable;
    @FXML
    public TableColumn<SwapData, String> swapIdColumn;
    @FXML
    public TableColumn<SwapData, String> dateColumn;
    @FXML
    public TableColumn<SwapData, String> statusColumn;
    @FXML
    public Button historyRefreshButton;
    @FXML
    public Label refreshHistoryText;
    @FXML
    public PieChart historyPieChart;
    @FXML
    public HBox asbHistoryHBox;
    @FXML
    public TableView<SwapData> asbHistoryTable;
    @FXML
    public TableColumn<SwapData, String> asbSwapIdColumn;
    @FXML
    public TableColumn<SwapData, String> asbDateColumn;
    @FXML
    public TableColumn<SwapData, String> asbStatusColumn;
    @FXML
    public Button asbHistoryRefreshButton;
    @FXML
    public Label asbRefreshHistoryText;
    @FXML
    public PieChart asbPieChart;
    @FXML
    public StackPane historyDonutPane;
    @FXML
    public Circle historyDonutHole;
    @FXML
    public Label historyDonutCount;
    @FXML
    public StackPane asbDonutPane;
    @FXML
    public Circle asbDonutHole;
    @FXML
    public Label asbDonutCount;
    public boolean initialized = false;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        super.initialize(url, rb);
        setHistoryTable();
        refreshHistoryList();
    }

    @Override
    protected void setupListeners() {
        historyTable.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, newValue) -> {
            if (newValue != null && newValue != oldValue) {
                resumeSwap(newValue.swapId());
            }
        });
    }

    @Override
    public Button getStartButton() {
        return null;
    }

    public void setHistoryTable() {
        // Both tables share their first columns, in the same order and at the same widths, so they line
        // up: Swap ID | Date | BTC | XMR | Price | Status. Swap History adds the Seller at the end, taking the rest
        // of the row; in ASB History, Status takes the rest. Widths are measured in the real font, and
        // each pair of matching columns gets the wider of the two.
        java.util.function.Function<SwapData, swap.helper.AsbEarnings.Entry> bought = row -> new swap.helper.AsbEarnings.Entry(row.sats(), row.xmrPico());
        java.util.function.Function<SwapData, swap.helper.AsbEarnings.Entry> sold = row -> asbAmounts.get(row.swapId());
        TableColumn<SwapData, String> btcColumn = amountColumn(bought, true, true);
        TableColumn<SwapData, String> xmrColumn = amountColumn(bought, false, true);
        TableColumn<SwapData, String> asbBtcColumn = amountColumn(sold, true, false);
        TableColumn<SwapData, String> asbXmrColumn = amountColumn(sold, false, false);
        TableColumn<SwapData, String> priceColumn = priceColumn(bought, true);
        TableColumn<SwapData, String> asbPriceColumn = priceColumn(sold, false);

        swapIdColumn.setCellValueFactory(param -> new SimpleStringProperty(param.getValue().shortSwapId()));
        swapIdColumn.setCellFactory(col -> fullIdOnHover());
        asbSwapIdColumn.setCellValueFactory(param -> new SimpleStringProperty(param.getValue().shortSwapId()));
        asbSwapIdColumn.setCellFactory(col -> fullIdOnHover());
        dateColumn.setCellValueFactory(param -> new SimpleStringProperty(param.getValue().date()));
        asbDateColumn.setCellValueFactory(param -> new SimpleStringProperty(param.getValue().date()));
        statusColumn.setCellValueFactory(param -> new SimpleStringProperty(param.getValue().status()));
        asbStatusColumn.setCellValueFactory(param -> new SimpleStringProperty(param.getValue().status()));

        // Who each swap was with; clicking a seller's name shows only that seller's swaps.
        TableColumn<SwapData, String> sellerColumn = new TableColumn<>("Seller");
        // Room for the start of the name and its badge; the full name is in the hover. Narrower gives the pie
        // beside the table more room (at 260 it came out small and the totals looked squeezed).
        sellerColumn.setPrefWidth(190);
        sellerColumn.setMinWidth(120);
        sellerColumn.setCellValueFactory(param -> new SimpleStringProperty(param.getValue().seller()));
        // Sorts by the name shown, not the full address behind it.
        sellerColumn.setComparator((a, b) -> swap.model.SellerDisplay.shortName(a).compareToIgnoreCase(swap.model.SellerDisplay.shortName(b)));
        sellerColumn.setCellFactory(col -> swap.gui.node.SellerTableColumns.sellerCell(this::showOnlySeller, false));

        historyTable.getColumns().setAll(java.util.List.of(swapIdColumn, dateColumn, btcColumn, xmrColumn, priceColumn, statusColumn, sellerColumn));
        asbHistoryTable.getColumns().setAll(java.util.List.of(asbSwapIdColumn, asbDateColumn, asbBtcColumn, asbXmrColumn, asbPriceColumn, asbStatusColumn));

        java.util.function.Supplier<java.util.List<SwapData>> bothTables = () -> {
            java.util.List<SwapData> all = new java.util.ArrayList<>(java.util.List.copyOf(historyObservableList));
            all.addAll(java.util.List.copyOf(asbHistoryObservableList));
            return all;
        };
        java.util.function.Supplier<java.util.List<String>> ids = () -> bothTables.get().stream().map(SwapData::shortSwapId).toList();
        java.util.function.Supplier<java.util.List<String>> dates = () -> bothTables.get().stream().map(SwapData::date).toList();
        java.util.function.Supplier<java.util.List<String>> btc = () -> java.util.List.of("0.00000000");
        java.util.function.Supplier<java.util.List<String>> xmr = () -> java.util.List.of("0.00000000");
        // From every swap, not only the shown ones: filtering by seller must not change any width.
        java.util.function.Supplier<java.util.List<String>> statuses = () -> java.util.List.copyOf(historyObservableList).stream().map(swap -> prettifySwapStatus(swap.status())).toList();
        java.util.List<Runnable> fits = java.util.List.of(
                swap.gui.node.SellerTableColumns.fitColumn(swapIdColumn, "Swap ID", null, true, ids),
                swap.gui.node.SellerTableColumns.fitColumn(asbSwapIdColumn, "Swap ID", null, true, ids),
                swap.gui.node.SellerTableColumns.fitColumn(dateColumn, "Date", null, true, dates),
                swap.gui.node.SellerTableColumns.fitColumn(asbDateColumn, "Date", null, true, dates),
                swap.gui.node.SellerTableColumns.fitColumn(btcColumn, "BTC paid", "Bitcoin you paid; hover for the exact amount", true, btc),
                swap.gui.node.SellerTableColumns.fitColumn(xmrColumn, "XMR bought", "Monero you bought (\"-\" if not recorded); hover for the exact amount", true, xmr),
                swap.gui.node.SellerTableColumns.fitColumn(asbBtcColumn, "BTC received", "Bitcoin received; hover for the exact amount", true, btc),
                swap.gui.node.SellerTableColumns.fitColumn(asbXmrColumn, "XMR sold", "Monero sold (\"-\" if not recorded); hover for the exact amount", true, xmr),
                swap.gui.node.SellerTableColumns.fitColumn(priceColumn, "Price", "Price of 1 XMR in BTC (BTC paid ÷ XMR bought)", true, btc),
                swap.gui.node.SellerTableColumns.fitColumn(asbPriceColumn, "Price", "Price of 1 XMR in BTC (BTC received ÷ XMR sold)", true, btc),
                swap.gui.node.SellerTableColumns.fitColumn(statusColumn, "Status", null, true, statuses));
        // Matching columns take the wider of the two widths, so their lines sit exactly above each other.
        java.util.List<java.util.List<TableColumn<SwapData, String>>> pairs = java.util.List.of(
                java.util.List.of(swapIdColumn, asbSwapIdColumn), java.util.List.of(dateColumn, asbDateColumn),
                java.util.List.of(btcColumn, asbBtcColumn), java.util.List.of(xmrColumn, asbXmrColumn), java.util.List.of(priceColumn, asbPriceColumn));
        Runnable align = () -> pairs.forEach(pair -> {
            double width = Math.max(pair.get(0).getMinWidth(), pair.get(1).getMinWidth());
            pair.forEach(column -> { column.setMinWidth(width); column.setPrefWidth(width); column.setMaxWidth(width); });
        });
        javafx.collections.ListChangeListener<SwapData> refit = change -> updateGui(() -> { fits.forEach(Runnable::run); align.run(); });
        for (java.util.List<TableColumn<SwapData, String>> pair : pairs) {
            // The fits re-measure when the theme sets the fonts; align again after each.
            pair.forEach(column -> column.minWidthProperty().addListener((o, before, after) -> javafx.application.Platform.runLater(align)));
        }
        align.run();
        historyObservableList.addListener(refit);
        asbHistoryObservableList.addListener(refit);

        // Totals under each table, right of its refresh button (Swap History's follow the seller filter).
        // Styled like the app's other stats (Liquidity page, donut centres): small grey captions over values,
        // stacked in a column between the table and the pie. Both columns take the wider of the two widths,
        // so both tables still end at the same edge.
        Totals historyTotals = new Totals(historyHBox, historyTable, "BTC PAID", "XMR BOUGHT");
        Totals asbTotals = new Totals(asbHistoryHBox, asbHistoryTable, "BTC RECEIVED", "XMR SOLD");
        Runnable sameWidth = () -> {
            double width = Math.max(historyTotals.box.prefWidth(-1), asbTotals.box.prefWidth(-1));
            for (javafx.scene.layout.VBox box : java.util.List.of(historyTotals.box, asbTotals.box)) {
                box.setMinWidth(width);
                box.setMaxWidth(width);
            }
        };
        Runnable updateTotals = () -> {
            // Swap History counts only finished buys: a refunded or cancelled swap bought nothing.
            java.util.List<SwapData> shown = java.util.List.copyOf(historyShown);
            java.util.List<SwapData> finished = shown.stream().filter(row -> swap.model.BuyOutcome.bought(row.status())).toList();
            historyTotals.set(finished, bought, shown.size() - finished.size());
            asbTotals.set(java.util.List.copyOf(asbHistoryObservableList), sold, -1);
        };
        javafx.collections.ListChangeListener<SwapData> totalsChange = change -> updateGui(() -> { updateTotals.run(); sameWidth.run(); });
        historyShown.addListener(totalsChange);
        asbHistoryObservableList.addListener(totalsChange);

        // Sorted views (following the header the user clicks); Swap History's sits on the seller filter.
        javafx.collections.transformation.SortedList<SwapData> historySorted = new javafx.collections.transformation.SortedList<>(historyShown);
        historySorted.comparatorProperty().bind(historyTable.comparatorProperty());
        historyTable.setItems(historySorted);
        javafx.collections.transformation.SortedList<SwapData> asbSorted = new javafx.collections.transformation.SortedList<>(asbHistoryObservableList);
        asbSorted.comparatorProperty().bind(asbHistoryTable.comparatorProperty());
        asbHistoryTable.setItems(asbSorted);
        asbHistoryTable.setSelectionModel(null);

        asbPieChart.setData(asbPieChartData);
        historyPieChart.setData(swapsPieChartData);
        // The chart's own minimum is wider than a narrow pie column: the ring then overflowed its column
        // into the totals however the column was capped. With no minimum it always fits the column.
        historyPieChart.setMinSize(0, 0);
        asbPieChart.setMinSize(0, 0);

        statusColumn.setCellFactory(col -> statusCell(false));
        asbStatusColumn.setCellFactory(col -> statusCell(true));
        historyTable.setPlaceholder(placeholderLabel("No swaps yet"));
        asbHistoryTable.setPlaceholder(placeholderLabel("No ASB events yet"));
        installCopySwapId(historyTable, this::showOnlySeller);
        installCopySwapId(asbHistoryTable, null);

        // Same ring ratio as the liquidity donut (radius 46 on its 160px chart,
        // which renders ~130px of pie after chart padding): keeps the hole sized
        // to the center labels at any pane size.
        // Each pie column is square and both are the same width: the ring keeps its size (it is set by the
        // card's height), the tables get the rest of the width, and both tables end at the same edge.
        // PIE_GAP on each side so the ring has room around it.
        // The side follows the card's height, but never more than the width left beside the table and the
        // totals: in a tall window the pie grew wider than that and pushed the totals off the window's edge.
        Runnable sizePies = () -> {
            double side = Math.max(historyDonutPane.getHeight(), asbDonutPane.getHeight()) + 2 * PIE_GAP;
            side = Math.min(side, roomForPie(historyHBox, historyTable, historyDonutPane, historyTotals.box));
            side = Math.min(side, roomForPie(asbHistoryHBox, asbHistoryTable, asbDonutPane, asbTotals.box));
            // Too narrow for a readable ring: no pie at all rather than a sliver.
            side = side < MIN_PIE_SIDE ? 0 : Math.floor(side);
            historyDonutPane.setVisible(side > 0);
            asbDonutPane.setVisible(side > 0);
            // With no pie, its column stays PIE_GAP wide so the totals keep a gap from the table.
            double column = side > 0 ? side : PIE_GAP;
            for (StackPane pane : new StackPane[] {historyDonutPane, asbDonutPane}) {
                if (pane.getPrefWidth() != column) {
                    // Fixed at the side (minimum too): with a lower minimum the card shrank the pie along with the
                    // table and the two pies came out different sizes. The cap above leaves the table its normal
                    // column widths, so a fixed pie no longer pushes anything off the window.
                    pane.setMinWidth(column);
                    pane.setPrefWidth(column);
                    pane.setMaxWidth(column);
                }
            }
        };
        javafx.beans.value.ChangeListener<Object> resizePies = (o, before, after) -> javafx.application.Platform.runLater(sizePies);
        for (javafx.scene.layout.Region region : new javafx.scene.layout.Region[] {historyHBox, asbHistoryHBox, historyDonutPane, asbDonutPane, historyTotals.box, asbTotals.box}) {
            region.widthProperty().addListener(resizePies);
            region.heightProperty().addListener(resizePies);
        }
        for (TableView<SwapData> table : java.util.List.of(historyTable, asbHistoryTable)) {
            table.getColumns().forEach(column -> {
                column.minWidthProperty().addListener(resizePies);
                // The cap reads the preferred widths, so follow them too.
                column.prefWidthProperty().addListener(resizePies);
            });
        }
        // Each pie keeps its size and is moved up or down so its centre lines up with its table's centre
        // (the pie column is centred on the whole card, which includes the refresh row under the table).
        centreOnTable(historyDonutPane, historyHBox, historyTable);
        centreOnTable(asbDonutPane, asbHistoryHBox, asbHistoryTable);
        historyDonutHole.radiusProperty().bind(Bindings.min(historyPieChart.widthProperty(), historyPieChart.heightProperty()).subtract(30).multiply(0.3538));
        asbDonutHole.radiusProperty().bind(Bindings.min(asbPieChart.widthProperty(), asbPieChart.heightProperty()).subtract(30).multiply(0.3538));
    }

    /**
     * Width the pie column may take in {@code card}: the card's inner width minus the table at its normal
     * column widths, the totals column and the pie's margins. Before the card is laid out the
     * width is 0: no limit then.
     */
    private static double roomForPie(HBox card, TableView<SwapData> table, StackPane pie, javafx.scene.layout.Region totals) {
        if (card.getWidth() <= 0) return Double.MAX_VALUE;
        // The table's normal column widths, not their minimums: the pie gets what is left and never squeezes the
        // seller names (with minimums, a tall window grew the pie and cut the names to a few letters).
        double tableMin = table.getColumns().stream().mapToDouble(TableColumn::getPrefWidth).sum()
                + table.snappedLeftInset() + table.snappedRightInset() + 2;
        javafx.scene.Node tableBox = table.getParent();
        javafx.geometry.Insets tableMargin = HBox.getMargin(tableBox);
        javafx.geometry.Insets pieMargin = HBox.getMargin(pie);
        double margins = (tableMargin == null ? 0 : tableMargin.getLeft() + tableMargin.getRight())
                + (pieMargin == null ? 0 : pieMargin.getLeft() + pieMargin.getRight())
                + (tableBox instanceof javafx.scene.layout.Region box ? box.snappedLeftInset() + box.snappedRightInset() : 0)
                + card.getSpacing() * (card.getChildren().size() - 1);
        double inner = card.getWidth() - card.snappedLeftInset() - card.snappedRightInset();
        // minWidth(-1), not getMinWidth(): the totals' minimum is set to USE_PREF_SIZE, which getMinWidth() returns as
        // -Infinity, so the cap came out infinite and the pie grew over the totals.
        return inner - tableMin - totals.minWidth(-1) - margins;
    }

    private static TableCell<SwapData, String> statusCell(boolean prettify) {
        return new TableCell<>() {
            @Override
            protected void updateItem(String status, boolean empty) {
                super.updateItem(status, empty);
                if (empty || status == null) {
                    setText(null);
                    setStyle("");
                    return;
                }
                setText(prettify ? prettifyAsbStatus(status) : prettifySwapStatus(status));
                setStyle("-fx-text-fill: " + pieColor(status) + ";");
            }
        };
    }

    private static Label placeholderLabel(String text) {
        Label label = new Label(text);
        label.setTextFill(Color.web("#9aa0a6"));
        return label;
    }

    /**
     * A BTC or XMR amount column: 8 decimals for both (BTC exact; XMR's last 4 digits are in the hover); "-" when it was not recorded;
     * the exact amount in the hover.
     */
    private static TableColumn<SwapData, String> amountColumn(java.util.function.Function<SwapData, swap.helper.AsbEarnings.Entry> amountOf, boolean bitcoin, boolean buyer) {
        TableColumn<SwapData, String> column = new TableColumn<>(bitcoin ? "BTC" : "XMR");
        java.util.function.Function<SwapData, String> text = row -> {
            swap.helper.AsbEarnings.Entry entry = amountOf.apply(row);
            long value = entry == null ? 0 : bitcoin ? entry.sats() : entry.xmrPico();
            if (value <= 0) return "-";
            return bitcoin ? swap.model.SellerDisplay.price(value / 100_000_000.0)
                    : new java.math.BigDecimal(value).movePointLeft(12).setScale(8, java.math.RoundingMode.DOWN).toPlainString();
        };
        column.setCellValueFactory(param -> new SimpleStringProperty(text.apply(param.getValue())));
        column.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                SwapData row = empty || getTableRow() == null ? null : getTableRow().getItem();
                swap.helper.AsbEarnings.Entry entry = row == null ? null : amountOf.apply(row);
                setText(empty ? null : value);
                long amount = entry == null ? 0 : bitcoin ? entry.sats() : entry.xmrPico();
                String exact = amount <= 0 ? null : bitcoin ? amount + " sats"
                        : new java.math.BigDecimal(amount).movePointLeft(12).stripTrailingZeros().toPlainString() + " XMR";
                // Swap History: a swap that did not finish bought nothing, so its agreed amounts are dimmed
                // and the hover says what happened.
                boolean notBought = buyer && row != null && amount > 0 && !swap.model.BuyOutcome.bought(row.status());
                setStyle(notBought ? NOT_BOUGHT_STYLE : "");
                setTooltip(empty ? null : amount <= 0 ? new Tooltip(NOT_RECORDED)
                        : new Tooltip(notBought ? swap.model.BuyOutcome.hover(row.status(), exact) : exact));
            }
        });
        column.setComparator((a, b) -> Double.compare(a.equals("-") ? -1 : Double.parseDouble(a), b.equals("-") ? -1 : Double.parseDouble(b)));
        return column;
    }

    /** Price of 1 XMR in BTC for each swap (8 decimals); "-" unless both amounts were recorded. */
    private static TableColumn<SwapData, String> priceColumn(java.util.function.Function<SwapData, swap.helper.AsbEarnings.Entry> amountOf, boolean buyer) {
        TableColumn<SwapData, String> column = new TableColumn<>("Price");
        column.setCellValueFactory(param -> {
            swap.helper.AsbEarnings.Entry entry = amountOf.apply(param.getValue());
            if (entry == null || entry.sats() <= 0 || entry.xmrPico() <= 0) return new SimpleStringProperty("-");
            // sats / 1e8 BTC for xmrPico / 1e12 XMR
            java.math.BigDecimal price = java.math.BigDecimal.valueOf(entry.sats()).movePointLeft(8)
                    .divide(java.math.BigDecimal.valueOf(entry.xmrPico()).movePointLeft(12), 8, java.math.RoundingMode.HALF_UP);
            return new SimpleStringProperty(price.toPlainString());
        });
        column.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                setText(empty ? null : value);
                SwapData row = empty || getTableRow() == null ? null : getTableRow().getItem();
                boolean notBought = buyer && row != null && !"-".equals(value) && !swap.model.BuyOutcome.bought(row.status());
                setStyle(notBought ? NOT_BOUGHT_STYLE : "");
                setTooltip(empty ? null : "-".equals(value) ? new Tooltip(NOT_RECORDED)
                        : notBought ? new Tooltip(swap.model.BuyOutcome.hover(row.status(), null)) : null);
            }
        });
        column.setComparator((a, b) -> Double.compare(a.equals("-") ? -1 : Double.parseDouble(a), b.equals("-") ? -1 : Double.parseDouble(b)));
        return column;
    }

    /**
     * The totals of a table: BTC, XMR and average price, each a small grey caption over its value (as on the
     * Liquidity page), stacked in a column between the table and the pie of {@code card}.
     */
    private static final class Totals {
        private final Label[] values = {new Label(), new Label(), new Label()};
        final javafx.scene.layout.VBox box = new javafx.scene.layout.VBox();

        Totals(HBox card, TableView<SwapData> table, String btcCaption, String xmrCaption) {
            String[] captions = {btcCaption, xmrCaption, "AVG PRICE"};
            for (int i = 0; i < 3; i++) {
                Label caption = new Label(captions[i]);
                caption.setTextFill(Color.web("#9aa0a6"));
                caption.setFont(javafx.scene.text.Font.font("Arial", javafx.scene.text.FontWeight.BOLD, 11));
                values[i].setTextFill(Color.web("#e7eaf0"));
                values[i].setFont(javafx.scene.text.Font.font("Menlo", 14));
                // Never cut: the numbers are always shown in full.
                caption.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
                values[i].setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
                if (i > 0) {
                    // Flexible gaps: the three stats spread over the table's height.
                    javafx.scene.layout.Region spacer = new javafx.scene.layout.Region();
                    javafx.scene.layout.VBox.setVgrow(spacer, javafx.scene.layout.Priority.ALWAYS);
                    box.getChildren().add(spacer);
                }
                box.getChildren().add(new javafx.scene.layout.VBox(3, caption, values[i]));
            }
            box.setAlignment(javafx.geometry.Pos.TOP_LEFT);
            // Right of the pie: the pie column already leaves room around its ring, so no gap on the left;
            // PIE_GAP on the right keeps the numbers off the card's edge.
            double left = 0;
            box.setPadding(new javafx.geometry.Insets(0, PIE_GAP, 0, left));
            box.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
            box.setVisible(false);
            // After the pie.
            card.getChildren().add(box);
            // Top level with the table's top edge, bottom level with its bottom edge.
            Runnable span = () -> {
                javafx.geometry.Bounds tableBounds = box.sceneToLocal(table.localToScene(table.getLayoutBounds()));
                double bottom = box.getHeight() - tableBounds.getMaxY();
                box.setPadding(new javafx.geometry.Insets(Math.max(0, tableBounds.getMinY()), PIE_GAP, Math.max(0, bottom), left));
            };
            javafx.beans.value.ChangeListener<Object> later = (o, before, after) -> javafx.application.Platform.runLater(span);
            table.boundsInParentProperty().addListener(later);
            table.heightProperty().addListener(later);
            box.heightProperty().addListener(later);
        }

        /** BTC and XMR add every swap where that amount was recorded; the average uses swaps with both. */
        /** {@code leftOut}: Swap History's swaps not counted (they bought nothing); -1 for ASB History, which counts every swap. */
        void set(java.util.List<SwapData> swaps, java.util.function.Function<SwapData, swap.helper.AsbEarnings.Entry> amountOf, int leftOut) {
            long sats = 0, pico = 0, bothSats = 0, bothPico = 0;
            int both = 0, withBtc = 0, withXmr = 0;
            for (SwapData swap : swaps) {
                swap.helper.AsbEarnings.Entry entry = amountOf.apply(swap);
                if (entry == null) continue;
                sats += Math.max(entry.sats(), 0);
                pico += Math.max(entry.xmrPico(), 0);
                if (entry.sats() > 0) withBtc++;
                if (entry.xmrPico() > 0) withXmr++;
                if (entry.sats() > 0 && entry.xmrPico() > 0) {
                    bothSats += entry.sats();
                    bothPico += entry.xmrPico();
                    both++;
                }
            }
            box.setVisible(sats > 0 || pico > 0 || leftOut > 0);
            values[0].setText(swap.model.SellerDisplay.price(sats / 100_000_000.0));
            values[1].setText(java.math.BigDecimal.valueOf(pico).movePointLeft(12).setScale(8, java.math.RoundingMode.DOWN).toPlainString());
            values[2].setText(bothPico == 0 ? "-" : java.math.BigDecimal.valueOf(bothSats).movePointLeft(8)
                    .divide(java.math.BigDecimal.valueOf(bothPico).movePointLeft(12), 8, java.math.RoundingMode.HALF_UP).toPlainString());
            // How many swaps each figure comes from (only swaps with that amount recorded count).
            boolean buyer = leftOut >= 0;
            values[0].setTooltip(new Tooltip(buyer ? swap.model.BuyOutcome.totalsHover(withBtc, swaps.size(), leftOut) : "From " + withBtc + " of " + swaps.size() + " swaps"));
            values[1].setTooltip(new Tooltip(buyer ? swap.model.BuyOutcome.totalsHover(withXmr, swaps.size(), leftOut) : "From " + withXmr + " of " + swaps.size() + " swaps"));
            values[2].setTooltip(new Tooltip(buyer ? swap.model.BuyOutcome.totalsHover(both, swaps.size(), leftOut) : "From " + both + " of " + swaps.size() + " swaps"));
        }
    }

    private static void centreOnTable(StackPane pie, HBox card, TableView<SwapData> table) {
        Runnable align = () -> {
            javafx.geometry.Bounds tableBounds = card.sceneToLocal(table.localToScene(table.getLayoutBounds()));
            double tableCentre = (tableBounds.getMinY() + tableBounds.getMaxY()) / 2;
            double pieCentre = pie.getLayoutY() + pie.getHeight() / 2;
            pie.setTranslateY(tableCentre - pieCentre);
        };
        javafx.beans.value.ChangeListener<Object> later = (o, before, after) -> javafx.application.Platform.runLater(align);
        table.layoutBoundsProperty().addListener(later);
        table.boundsInParentProperty().addListener(later);
        pie.layoutBoundsProperty().addListener(later);
        pie.layoutYProperty().addListener(later);
        card.heightProperty().addListener(later);
    }

    /** Space left and right of each pie, in px. */
    private static final double PIE_GAP = 24;
    /** Hover on a "-" amount or price. Finished v5 swaps keep no amounts in the database, and 0.1.0 logged only the BTC one. */
    /** Agreed amounts of a swap that bought nothing (refunded, cancelled, unfinished): dimmed. */
    static final String NOT_BOUGHT_STYLE = "-fx-text-fill: #6b7079;";

    static final String NOT_RECORDED = "Not recorded for this swap. Outpost 0.1.0 and earlier did not save it.";
    /** Below this width the pie column is hidden (the ring would be too small to read). */
    private static final double MIN_PIE_SIDE = 120;

    /** A short swap id cell whose hover shows the full id. */
    private static TableCell<SwapData, String> fullIdOnHover() {
        return new TableCell<>() {
            @Override
            protected void updateItem(String text, boolean empty) {
                super.updateItem(text, empty);
                SwapData swap = empty || getTableRow() == null ? null : getTableRow().getItem();
                setText(empty ? null : text);
                setTooltip(swap == null ? null : new Tooltip(swap.swapId()));
            }
        };
    }

    /** Shows only the swaps with {@code seller} in the table and the donut, with a way back to all of them. */
    private void showOnlySeller(String seller) {
        historyShown.setPredicate(swap -> seller.equals(swap.seller()));
        historyFilterText.setText("Swaps with " + swap.model.SellerDisplay.shortName(seller) + " (" + swap.model.SellerDisplay.kind(seller).tag + ")");
        setFilterShown(true);
        buildSwapPieChart();
    }

    @FXML
    private void onShowAllSwaps() {
        historyShown.setPredicate(null);
        setFilterShown(false);
        buildSwapPieChart();
    }

    private void setFilterShown(boolean shown) {
        // Only visibility changes: the line keeps its place, so the page does not move.
        historyFilterText.setVisible(shown);
        historyShowAll.setVisible(shown);
    }

    private static void installCopySwapId(TableView<SwapData> table, java.util.function.Consumer<String> showOnlySeller) {
        table.setRowFactory(tv -> {
            TableRow<SwapData> row = new TableRow<>();
            MenuItem copyItem = new MenuItem("Copy Swap ID");
            copyItem.setOnAction(e -> {
                if (row.getItem() == null) return;
                ClipboardContent content = new ClipboardContent();
                content.putString(row.getItem().swapId());
                Clipboard.getSystemClipboard().setContent(content);
                row.setStyle("-fx-background-color: rgba(39,190,77,0.25);");
                PauseTransition flash = new PauseTransition(Duration.seconds(1.2));
                flash.setOnFinished(ev -> row.setStyle(""));
                flash.play();
            });
            ContextMenu menu = new ContextMenu(copyItem);
            if (showOnlySeller != null) {
                MenuItem copySeller = new MenuItem("Copy seller address");
                copySeller.setOnAction(e -> { if (row.getItem() != null) swap.gui.node.SellerTableColumns.copy(row.getItem().seller()); });
                MenuItem onlySeller = new MenuItem("Show only this seller");
                onlySeller.setOnAction(e -> { if (row.getItem() != null) showOnlySeller.accept(row.getItem().seller()); });
                menu.getItems().addAll(copySeller, onlySeller);
                // Seller items only for swaps whose seller is recorded.
                menu.setOnShowing(e -> {
                    boolean known = row.getItem() != null && !row.getItem().seller().isEmpty();
                    copySeller.setVisible(known);
                    onlySeller.setVisible(known);
                });
            }
            row.setContextMenu(menu);
            // A secondary press must not move the selection: on the client table
            // selection is what resumes a swap.
            row.addEventFilter(MouseEvent.MOUSE_PRESSED, e -> {
                if (e.getButton() == MouseButton.SECONDARY) e.consume();
            });
            return row;
        });
    }

    private static void flashRefreshIcon(Button button) {
        if (!(button.getGraphic() instanceof FontAwesomeIconView icon)) return;
        icon.setFill(Color.web("#27be4d"));
        PauseTransition flash = new PauseTransition(Duration.seconds(1.2));
        flash.setOnFinished(e -> icon.setFill(Color.WHITE));
        flash.play();
    }

    private static String tipText(String name, double count, double total) {
        String share = total > 0 ? " (" + Math.round(count * 100 / total) + "%)" : "";
        return name + ": " + (long) count + share;
    }

    /**
     * Swap History shows the engine's status names as they are (XMR_REDEEMED, REFUND_PENDING, ...), all of
     * them: rewording only some made the column inconsistent (decided 2026-10-17, reaffirmed 2026-11-30).
     * Only ASB History is reworded, since the seller's states are a different set.
     */
    static String prettifySwapStatus(String status) {
        return status;
    }

    static String prettifyAsbStatus(String status) {
        return switch (status) {
            case "started", "Started" -> "Started";
            case "bitcoin lock transaction in mempool", "Bitcoin lock transaction in mempool" ->
                    "BTC lock seen (mempool)";
            case "btc is locked", "Bitcoin locked" -> "BTC locked";
            case "xmr is ready to lock", "Monero ready to lock" -> "XMR ready to lock";
            case "xmr lock transaction constructed", "Monero lock transaction constructed" ->
                    "XMR lock constructed";
            case "xmr lock transaction sent", "Monero lock transaction sent" -> "XMR lock sent";
            case "xmr lock transfer proof sent", "Monero lock transfer proof sent" ->
                    "XMR lock proof sent";
            case "xmr is locked", "Monero locked" -> "XMR locked";
            case "encrypted signature is learned", "Encrypted signature learned" ->
                    "Signature learned";
            case "bitcoin redeem transaction published", "Bitcoin redeem transaction published" ->
                    "BTC redeem published";
            case "btc is redeemed", "Done: BtcRedeemed" -> "BTC redeemed";
            case "waiting for cancel timelock expiration", "Waiting for cancel timelock to expire" ->
                    "Waiting for cancel timelock";
            case "cancel timelock is expired", "Cancel timelock is expired" -> "Cancel timelock expired";
            case "btc is cancelled", "Bitcoin cancel transaction published" -> "Cancelled";
            case "btc is punishable", "Bitcoin punishable" -> "Punishable";
            case "btc is punished", "Done: BtcPunished" -> "Punished";
            case "btc is refunded", "Done: BtcEarlyRefunded" -> "BTC refunded";
            case "btc is early refundable", "Bitcoin early refundable" -> "BTC early refundable";
            case "btc is early refunded" -> "BTC early refunded";
            case "xmr is refunded", "Monero refund transaction published", "Done: XmrRefunded" ->
                    "XMR refunded";
            case "xmr is refundable", "Monero refundable" -> "XMR refundable";
            case "xmr refund tx is constructed", "Monero refund transaction constructed" ->
                    "XMR refund constructed";
            case "xmr refund tx is published" -> "XMR refund published";
            case "btc withhold published", "Bitcoin withhold transaction published" -> "BTC withheld";
            case "btc withheld", "Done: BtcWithheld" -> "BTC withheld";
            case "btc mercy granted", "Bitcoin mercy initiated" -> "Mercy initiated";
            case "btc mercy published", "Bitcoin mercy published" -> "Mercy published";
            case "btc mercy confirmed", "Done: BtcMercyConfirmed" -> "Mercy confirmed";
            case "safely aborted", "Done: SafelyAborted" -> "Safely aborted";
            default -> status;
        };
    }

    static String canonicalAsbStatus(String status) {
        return switch (prettifyAsbStatus(status)) {
            case "BTC locked" -> "btc is locked";
            case "XMR locked" -> "xmr is locked";
            case "BTC redeemed" -> "btc is redeemed";
            case "Cancelled", "Cancel timelock expired", "Waiting for cancel timelock" ->
                    "btc is cancelled";
            case "Punished", "Punishable" -> "btc is punished";
            case "BTC refunded", "BTC early refunded", "BTC early refundable" -> "btc is refunded";
            case "XMR refunded", "XMR refundable", "XMR refund constructed", "XMR refund published" ->
                    "xmr is refunded";
            case "Safely aborted" -> "safely aborted";
            default -> status;
        };
    }

    public void refreshHistoryList() {
        refreshSwapHistoryList();
        refreshAsbHistoryList();
    }

    private void refreshSwapHistoryList() {
        GUISwap.executorService.submit(() -> {
            if (GUISwap.appSwap == null) return;
            updateGui(() -> {
                refreshHistoryText.setText("Loading history...");
            });

            GetHistoryRequest getHistoryRequest = new GetHistoryRequest(GUISwap.appSwap.getParams());
            GetHistoryResponse history = GUISwap.appSwap.getHistory(getHistoryRequest);
            historyObservableList.setAll(history.getSwaps());
            buildSwapPieChart();

            updateGui(() -> {
                refreshHistoryText.setText("");
            });
            initialized = true;
        });
    }

    public void refreshAsbHistoryList() {
        GUISwap.executorService.submit(() -> {
            if (GUISwap.appSwap == null) return;
            updateGui(() -> {
                asbRefreshHistoryText.setText("Loading history...");
            });

            GetHistoryRequest getHistoryRequest = new GetHistoryRequest(GUISwap.appSwap.getParams());
            GetHistoryResponse asbHistory = GUISwap.appAsb.getHistory(getHistoryRequest);
            asbAmounts = swap.helper.AsbEarnings.load().entries();
            asbHistoryObservableList.setAll(asbHistory.getSwaps());
            buildAsbPieChart();

            updateGui(() -> {
                asbRefreshHistoryText.setText("");
            });
        });
    }

    @FXML
    public void refreshSwapHistoryButton() {
        flashRefreshIcon(historyRefreshButton);
        refreshSwapHistoryList();
    }

    @FXML
    public void refreshAsbHistoryButton() {
        flashRefreshIcon(asbHistoryRefreshButton);
        refreshAsbHistoryList();
    }

    // Terminal or nothing-to-resume statuses: resuming these either cannot
    // work (a swap whose only persisted state is Started never locked
    // anything - reported as SAFELY_ABORTED) or would loop forever against a
    // finished trade. BTC_REDEEMED is deliberately ABSENT: it is not terminal
    // for bob - the XMR lock sweep still has to run.
    private static final java.util.Set<String> NON_RESUMABLE_STATUSES = java.util.Set.of(
            "SAFELY_ABORTED", "XMR_REDEEMED", "REFUNDED", "PARTIALLY_REFUNDED", "PUNISHED", "INVALID_STATE");

    public static boolean isNonResumableStatus(String status) {
        return status != null && NON_RESUMABLE_STATUSES.contains(status);
    }

    private static final java.util.Set<String> nonResumableWarned = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public void resumeSwap(String swapId) {
        if (swapId != null && !swapId.isEmpty()) {
            // Zombie guard: a swap in a terminal/pre-lock state must not be
            // auto-resumed (or re-resumed on error), otherwise every unlock
            // and every error restarts a doomed swap forever. Warn once per
            // swap so refresh-driven re-invocations cannot spam the log.
            Optional<SwapData> zombie = historyObservableList.stream()
                    .filter(swapData -> swapData.swapId().equals(swapId))
                    .filter(swapData -> isNonResumableStatus(swapData.status()))
                    .findAny();
            if (zombie.isPresent()) {
                if (nonResumableWarned.add(swapId)) {
                    MainController.getInstance().printSwapLogLn(LogType.WARN,
                            "Swap " + swapId + " is already terminal (" + zombie.get().status()
                                    + "). Nothing to resume.", false);
                }
                return;
            }

            if (GUISwap.isSwapRunning()) {
                MainController.getInstance().printSwapLogLn(LogType.INFO, "Could not start swap: Another swap is already running.", false);
                return;
            }

            SwapsController activeSwapsController = MainController.getInstance().getSwapsController();
            activeSwapsController.beginSwapAction();
            activeSwapsController.setProgress(-1.0f);
            activeSwapsController.prepareSwapDisplay("Resuming swap...", "resuming");
            activeSwapsController.startResumeHeartbeat();
            boolean started = maybeStartSwapThread(() -> {
                GUISwap.appSwap.getProxy().ifPresentOrElse(proxy -> {
                    long swapsAccount = HelperSwapsDb.getInstance().getSwapsAccount(swapId);
                    SwapsWallet swapsWallet = SwapsWallet.getInstance();
                    int swapsReceiveIndex = swapsWallet.getNextReceiveIndex(WhirlpoolAccount.SWAPS_DEPOSIT, AddressType.SEGWIT_NATIVE);
                    int swapsChangeIndex = swapsWallet.getNextChangeIndex(WhirlpoolAccount.SWAPS_DEPOSIT, AddressType.SEGWIT_NATIVE);
                    ResumeRequest resumeRequest = new ResumeRequest(GUISwap.appSwap.getSeedAsBase64(), swapId, GUISwap.appSwap.getElectrumServer(), proxy, GUISwap.appSwap.getParams(), GUISwap.appSwap.getProxyPort(), swapsAccount, swapsReceiveIndex, swapsChangeIndex, HelperProperties.dojoUrl, HelperProperties.dojoApiKey);
                    GUISwap.appSwap.resume(resumeRequest);
                }, () -> activeSwapsController.failSwapStart("Tor is not ready yet, so the swap was not resumed. Wait for the Tor indicator to turn ready, then resume it again."));

            });

            if (started) {
                updateGui(() -> {
                    MainController.getInstance().printSwapLogLn(LogType.INFO, "Resuming swap: " + swapId, false);
                    MainController.getInstance().printSwapLogLn(LogType.INFO, "Please wait...", false);
                    historyTable.getSelectionModel().clearSelection();
                });
            }

            if (!started) {
                activeSwapsController.stopResumeHeartbeat();
                MainController.getInstance().printSwapLogLn(LogType.INFO, "Could not start swap: Another swap is already running.", false);
            }
        }
    }

    private void buildSwapPieChart() {
        AtomicLong countBtcLocked = new AtomicLong(0);
        AtomicLong countXmrLocked = new AtomicLong(0);
        AtomicLong countBtcRedeemed = new AtomicLong(0);
        AtomicLong countXmrRedeemed = new AtomicLong(0);
        AtomicLong countCanceled = new AtomicLong(0);
        AtomicLong countRefundPending = new AtomicLong(0);
        AtomicLong countPunished = new AtomicLong(0);
        AtomicLong countBtcRefunded = new AtomicLong(0);
        AtomicLong countPartiallyRefunded = new AtomicLong(0);
        AtomicLong countSafelyAborted = new AtomicLong(0);

        // The donut follows the table: every swap, or only the chosen seller's.
        java.util.List.copyOf(historyShown).forEach(swapData -> {
            switch (SwapData.Status.valueOf(swapData.status())) {
                case BTC_LOCKED -> countBtcLocked.getAndIncrement();
                case XMR_LOCKED -> countXmrLocked.getAndIncrement();
                case BTC_REDEEMED -> countBtcRedeemed.getAndIncrement();
                case XMR_REDEEMED -> countXmrRedeemed.getAndIncrement();
                case CANCELLED -> countCanceled.getAndIncrement();
                case REFUND_PENDING -> countRefundPending.getAndIncrement();
                case REFUNDED -> countBtcRefunded.getAndIncrement();
                case PARTIALLY_REFUNDED -> countPartiallyRefunded.getAndIncrement();
                case PUNISHED -> countPunished.getAndIncrement();
                case SAFELY_ABORTED -> countSafelyAborted.getAndIncrement();
            }
        });

        updateGui(() -> {
            swapsPieChartData.setAll(
                    new PieChart.Data(SwapData.Status.BTC_LOCKED.toString(), countBtcLocked.get()),
                    new PieChart.Data(SwapData.Status.XMR_LOCKED.toString(), countXmrLocked.get()),
                    new PieChart.Data(SwapData.Status.BTC_REDEEMED.toString(), countBtcRedeemed.get()),
                    new PieChart.Data(SwapData.Status.XMR_REDEEMED.toString(), countXmrRedeemed.get()),
                    new PieChart.Data(SwapData.Status.CANCELLED.toString(), countCanceled.get()),
                    new PieChart.Data(SwapData.Status.REFUND_PENDING.toString(), countRefundPending.get()),
                    new PieChart.Data(SwapData.Status.REFUNDED.toString(), countBtcRefunded.get()),
                    new PieChart.Data(SwapData.Status.PARTIALLY_REFUNDED.toString(), countPartiallyRefunded.get()),
                    new PieChart.Data(SwapData.Status.PUNISHED.toString(), countPunished.get()),
                    new PieChart.Data(SwapData.Status.SAFELY_ABORTED.toString(), countSafelyAborted.get())
            );

            double swapsTotal = swapsPieChartData.stream().mapToDouble(PieChart.Data::getPieValue).sum();
            swapsPieChartData.forEach(d -> {
                Tooltip tip = new Tooltip();
                tip.setText(tipText(d.getName(), d.getPieValue(), swapsTotal));
                Tooltip.install(d.getNode(), tip);
                d.getNode().setStyle("-fx-pie-color: " + pieColor(d.getName()) + ";");
            });
            historyDonutCount.setText(String.valueOf((long) swapsTotal));
        });
    }

    private void buildAsbPieChart() {
        final String BTC_LOCKED = "btc is locked";
        final String XMR_LOCKED = "xmr is locked";
        final String BTC_REDEEMED = "btc is redeemed";
        final String CANCELLED = "btc is cancelled";
        final String PUNISHED = "btc is punished";
        final String BTC_REFUNDED = "btc is refunded";
        final String XMR_REFUNDED = "xmr is refunded";
        final String SAFELY_ABORTED = "safely aborted";

        AtomicLong countBtcLocked = new AtomicLong(0);
        AtomicLong countXmrLocked = new AtomicLong(0);
        AtomicLong countBtcRedeemed = new AtomicLong(0);
        AtomicLong countCanceled = new AtomicLong(0);
        AtomicLong countPunished = new AtomicLong(0);
        AtomicLong countBtcRefunded = new AtomicLong(0);
        AtomicLong countXmrRefunded = new AtomicLong(0);
        AtomicLong countSafelyAborted = new AtomicLong(0);
        AtomicLong countInFlightPastLock = new AtomicLong(0);

        asbHistoryObservableList.forEach(swapData -> {
            // States after the BTC lock that the pie has no slice for (proof sent,
            // redeem published, ...) still count as active work.
            if (AsbActivityStats.isInFlightPastLock(canonicalAsbStatus(swapData.status()))) {
                countInFlightPastLock.getAndIncrement();
            }
            switch (canonicalAsbStatus(swapData.status())) {
                case BTC_LOCKED -> countBtcLocked.getAndIncrement();
                case XMR_LOCKED -> countXmrLocked.getAndIncrement();
                case BTC_REDEEMED -> countBtcRedeemed.getAndIncrement();
                case CANCELLED -> countCanceled.getAndIncrement();
                case PUNISHED -> countPunished.getAndIncrement();
                case BTC_REFUNDED -> countBtcRefunded.getAndIncrement();
                case XMR_REFUNDED -> countXmrRefunded.getAndIncrement();
                case SAFELY_ABORTED -> countSafelyAborted.getAndIncrement();
            }
        });

        updateGui(() -> {
            asbPieChartData.setAll(
                    new PieChart.Data(BTC_LOCKED, countBtcLocked.get()),
                    new PieChart.Data(XMR_LOCKED, countXmrLocked.get()),
                    new PieChart.Data(BTC_REDEEMED, countBtcRedeemed.get()),
                    new PieChart.Data(CANCELLED, countCanceled.get()),
                    new PieChart.Data(PUNISHED, countPunished.get()),
                    new PieChart.Data(BTC_REFUNDED, countBtcRefunded.get()),
                    new PieChart.Data(XMR_REFUNDED, countXmrRefunded.get()),
                    new PieChart.Data(SAFELY_ABORTED, countSafelyAborted.get())
            );

            double asbTotal = asbPieChartData.stream().mapToDouble(PieChart.Data::getPieValue).sum();
            asbPieChartData.forEach(d -> {
                Tooltip tip = new Tooltip();
                tip.setText(tipText(prettifyAsbStatus(d.getName()), d.getPieValue(), asbTotal));
                Tooltip.install(d.getNode(), tip);
                d.getNode().setStyle("-fx-pie-color: " + pieColor(d.getName()) + ";");
            });
            asbDonutCount.setText(String.valueOf((long) asbTotal));
        });

        // Glanceable counts for the Liquidity dashboard's activity strip; the
        // full table + status pie stay on this page (no duplication).
        long total = asbHistoryObservableList.size();
        long completed = countBtcRedeemed.get() + countPunished.get();
        long active = AsbActivityStats.active(countBtcLocked.get(), countXmrLocked.get(), countInFlightPastLock.get());
        long settled = completed + Math.max(0, total - completed - active);
        int successPercent = settled > 0 ? (int) Math.round(completed * 100.0 / settled) : 0;
        LiquidityController liquidityController = LiquidityController.getInstance();
        if (liquidityController != null)
            liquidityController.updateAsbActivity(total, completed, active, successPercent);
    }

    private static String pieColor(String status) {
        String name = canonicalAsbStatus(status).toUpperCase();
        if (name.contains("REDEEM")) return "#8f1a14";
        if (name.contains("XMR REFUND")) return "#7a4d9e"; // distinct from BTC refund grey: a swap can have BOTH slices
        if (name.contains("LOCK")) return "#be7327";
        if (name.contains("CANCEL")) return "#8a8f96";
        if (name.contains("REFUND")) return "#4d5259";
        if (name.contains("PUNISH")) return "#7b1a1a";
        return "#b9bec6";
    }

    public boolean checkIncompleteSwaps() {
        Optional<SwapData> firstIncompleteSwap = historyObservableList.stream().filter(swapData -> {
            String status = swapData.status();
            return !status.equals("XMR_REDEEMED") && !status.equals("BTC_REDEEMED") && !status.equals("REFUNDED") && !status.equals("PARTIALLY_REFUNDED") && !status.equals("PUNISHED") && !status.equals("SAFELY_ABORTED");
        }).findAny();

        if (firstIncompleteSwap.isPresent()) {
            MainController.getInstance().printSwapLogLn(LogType.HIGHLIGHT, "Incomplete swap found: " + firstIncompleteSwap.get().swapId() + ". Please resume first before starting a new swap.", false);
            return true;
        } else {
            return false;
        }
    }
}
