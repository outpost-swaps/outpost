package swap.gui.node;

import java.util.List;
import java.util.function.DoubleSupplier;
import java.util.function.ToDoubleFunction;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import swap.model.Seller;
import swap.model.SellerDisplay;

/**
 * The columns of the Sellers table: a short name with how the seller is reached (onion, dns, ip),
 * its min and max, price, distance from the market and refund. The full address is in the tooltip.
 * The tag sits after the name. Shared by the Swaps page and the screenshot harness, so what is reviewed is what ships.
 */
public final class SellerTableColumns {
    private SellerTableColumns() {}

    /** Fills {@code table} with the seller columns; {@code market} gives the market price (0 if unknown). */
    public static void install(PercentTableView<Seller> table, DoubleSupplier market) {
        install(table, market, null);
    }

    /** As above, with {@code recordOf} (optional) giving your own track record with a seller, shown as a dot. */
    public static void install(PercentTableView<Seller> table, DoubleSupplier market,
                               java.util.function.Function<String, swap.model.SellerRecord> recordOf) {
        install(table, (ToDoubleFunction<Seller>) seller -> market.getAsDouble(), recordOf);
    }

    /**
     * As above, with {@code marketFor} giving the market price each seller's quote is compared with (the spot when
     * that quote arrived: compared with the live spot, an old quote drifted after a market move), 0 if unknown.
     */
    public static void install(PercentTableView<Seller> table, ToDoubleFunction<Seller> marketFor,
                               java.util.function.Function<String, swap.model.SellerRecord> recordOf) {
        PercentTableColumn<Seller, String> seller = new PercentTableColumn<>("Seller");
        seller.setPercentWidth(95);
        seller.setCellValueFactory(row -> new SimpleStringProperty(row.getValue().multiaddr()));
        seller.setComparator((a, b) -> SellerDisplay.shortName(a).compareToIgnoreCase(SellerDisplay.shortName(b)));
        seller.setCellFactory(column -> sellerCell(null, true, recordOf));

        PercentTableColumn<Seller, String> min = new PercentTableColumn<>("Min");
        min.setPercentWidth(1);
        min.setCellValueFactory(row -> new SimpleStringProperty(SellerDisplay.amount(row.getValue().minQuantity())));

        PercentTableColumn<Seller, String> max = new PercentTableColumn<>("Max");
        max.setPercentWidth(1);
        max.setCellValueFactory(row -> new SimpleStringProperty(SellerDisplay.amount(row.getValue().maxQuantity())));

        // Hover: the headers say what the column is, each value shows its exact amount.
        headerTip(min, "Min", "Smallest swap this seller accepts, in BTC", widest("<0.0001", "dd.dddd"));
        headerTip(max, "Max", "Largest swap this seller accepts, in BTC", widest("<0.0001", "dd.dddd"));
        min.setCellFactory(column -> amountCell(true));
        max.setCellFactory(column -> amountCell(false));

        PercentTableColumn<Seller, String> price = new PercentTableColumn<>("XMR Price");
        price.setPercentWidth(1);
        price.setCellValueFactory(row -> new SimpleStringProperty(SellerDisplay.price(row.getValue().price())));

        // "Spot" (the top bar says XMR SPOT; the hover explains it) keeps the title, and so the column, short.
        PercentTableColumn<Seller, String> delta = new PercentTableColumn<>("Spot");
        delta.setPercentWidth(1);
        delta.setCellValueFactory(row -> new SimpleStringProperty(
                SellerDisplay.delta(SellerDisplay.deltaPercent(row.getValue().price(), marketFor.applyAsDouble(row.getValue())))));
        delta.setCellFactory(column -> styledCell(text -> {
            double percent = text == null || text.equals("-") ? Double.NaN : Double.parseDouble(text.replace("%", ""));
            return SellerDisplay.deltaStyleClass(percent);
        }));

        PercentTableColumn<Seller, String> refund = new PercentTableColumn<>("Refund");
        refund.setPercentWidth(1);
        refund.setCellValueFactory(row -> {
            String policy = row.getValue().refundPolicy();
            return new SimpleStringProperty(policy == null || policy.isEmpty() ? "-" : policy);
        });
        refund.setCellFactory(column -> styledCell(text -> text != null && !text.equals("-") && !text.equals("100%") ? "seller-refund-partial" : null));

        headerTip(price, "Price", "Price of 1 XMR, in BTC", widest("0.0ddddddd"));
        headerTip(delta, "Spot", "The seller's price compared with the XMR spot price when the seller quoted it", widest("+dd.d%", "-dd.d%"));
        headerTip(refund, "Refund", "The share of your Bitcoin a cancelled swap returns", widest("100%", "dd.d%"));

        // Text cells holding numbers sort by the number, not alphabetically.
        for (PercentTableColumn<Seller, String> numeric : List.of(min, max, price, delta, refund)) {
            numeric.setComparator(SellerTableColumns::compareNumbers);
        }

        // No guessed percentages: every number column is exactly as wide as its widest content (title with
        // its sort arrow, or a value), measured below; the Seller column (whose names have a hover) takes
        // all the remaining space. So nothing is cut off and no number column carries spare room.
        seller.setMinWidth(96);

        // Price and its distance from spot come first (what people compare), then the limits.
        table.getTableView().getColumns().setAll(List.of(seller, price, delta, min, max, refund));
        table.getTableView().setColumnResizePolicy(javafx.scene.control.TableView.CONSTRAINED_RESIZE_POLICY);
    }

    /**
     * Width samples for every digit: each pattern with its "d"s replaced by 0, 1, ... 9. The app's font gives
     * digits different widths, so one sample price ("0.00814700") was narrower than "0.00666666", which was
     * cut to "0.006666..." (2026-11-30). Measuring the widest digit in every place fits any value.
     */
    static String[] widest(String... patterns) {
        List<String> samples = new java.util.ArrayList<>();
        for (String pattern : patterns) {
            if (!pattern.contains("d")) { samples.add(pattern); continue; }
            for (char digit = '0'; digit <= '9'; digit++) samples.add(pattern.replace('d', digit));
        }
        return samples.toArray(new String[0]);
    }

    /**
     * Cheapest first, the order the table uses until a column header is clicked: rows arrive in no order,
     * and unsorted they hopped around as each answer came in (2026-11-30).
     */
    public static List<Seller> cheapestFirst(java.util.Collection<Seller> sellers) {
        List<Seller> sorted = new java.util.ArrayList<>(sellers);
        sorted.sort(java.util.Comparator.comparingDouble(Seller::price)
                .thenComparing(seller -> SellerDisplay.shortName(seller.multiaddr())));
        return sorted;
    }

    /**
     * What a sorted column header adds around its title text, measured: the header's own title padding
     * (7 + 7 px), the sort arrow area (11 px) and the header's edge (1 px).
     */
    private static final double HEADER_AROUND_TITLE = 26;
    /** A value cell's padding (measured: 7 + 7 px). */
    private static final double CELL_PADDING = 14;
    /** Rounding slack, so a measured width never comes out a pixel short. */
    private static final double SLACK = 3;

    private static double textWidth(String text, javafx.scene.text.Font font) {
        javafx.scene.text.Text measure = new javafx.scene.text.Text(text);
        measure.setFont(font);
        return measure.getLayoutBounds().getWidth();
    }

    /**
     * A column title with a hover; the label replaces the column's own text so the sort arrow still shows.
     * The column's minimum width is measured from the real fonts and padding (header title with its sort
     * arrow, or the widest of {@code samples} as a value, whichever is wider), and measured again whenever
     * the theme sets the font, so it is exact on every system: nothing is cut off and nothing is spare.
     */
    private static void headerTip(PercentTableColumn<Seller, String> column, String title, String tip, String... samples) {
        fitColumn(column, title, tip, false, () -> List.of(samples));
    }

    /**
     * Gives {@code column} a title label (with {@code tip} as hover, if any) and a width measured from the
     * real fonts: the title with its sort arrow, or the widest of {@code samples} as a value. With
     * {@code fixed} the column is exactly that wide, so a constrained table gives all spare room to its
     * other columns. Returns the measuring step, to run again when the values change.
     */
    public static Runnable fitColumn(javafx.scene.control.TableColumn<?, ?> column, String title, String tip, boolean fixed,
                                     java.util.function.Supplier<? extends java.util.Collection<String>> samples) {
        Label label = new Label(title);
        // The header already pads its title; padding this label too doubled the gap before the sort arrow.
        label.setStyle("-fx-padding: 0;");
        if (tip != null) {
            Tooltip.install(label, new Tooltip(tip));
        }
        column.setText(null);
        column.setGraphic(label);
        Runnable fit = () -> {
            javafx.scene.text.Font bold = label.getFont();
            javafx.scene.text.Font plain = javafx.scene.text.Font.font(bold.getFamily(), bold.getSize());
            // The title's own width in its real font (once the theme has set it), plus the header around it.
            double needed = label.prefWidth(-1) + HEADER_AROUND_TITLE;
            for (String sample : samples.get()) {
                if (sample != null) {
                    needed = Math.max(needed, textWidth(sample, plain) + CELL_PADDING);
                }
            }
            double width = Math.ceil(needed + SLACK);
            column.setMinWidth(width);
            if (fixed) {
                column.setMaxWidth(width);
                column.setPrefWidth(width);
            }
        };
        fit.run();
        label.fontProperty().addListener((observable, before, after) -> fit.run());
        label.paddingProperty().addListener((observable, before, after) -> fit.run());
        // Measured again once the theme has styled and laid out the header.
        label.layoutBoundsProperty().addListener((observable, before, after) -> fit.run());
        return fit;
    }

    /** A min or max cell: the rounded amount, with the exact amount in BTC on hover. */
    private static TableCell<Seller, String> amountCell(boolean minimum) {
        return new TableCell<>() {
            @Override
            protected void updateItem(String text, boolean empty) {
                super.updateItem(text, empty);
                Seller seller = empty || getTableRow() == null ? null : getTableRow().getItem();
                if (empty || text == null || seller == null) {
                    setText(null);
                    setTooltip(null);
                    return;
                }
                setText(text);
                setTooltip(new Tooltip(SellerDisplay.exactAmount(minimum ? seller.minQuantity() : seller.maxQuantity())));
            }
        };
    }

    private static TableCell<Seller, String> styledCell(java.util.function.Function<String, String> styleFor) {
        return new TableCell<>() {
            @Override
            protected void updateItem(String text, boolean empty) {
                super.updateItem(text, empty);
                getStyleClass().removeIf(style -> style.startsWith("seller-delta-") || style.equals("seller-refund-partial"));
                if (empty || text == null) {
                    setText(null);
                    return;
                }
                setText(text);
                String style = styleFor.apply(text);
                if (style != null) {
                    getStyleClass().add(style);
                }
            }
        };
    }

    /**
     * A seller cell: the start of its name, cut with "…", and its onion/dns/ip tag at the right edge;
     * the full address in the hover. {@code onNameClick} (optional) runs when the name is clicked, and
     * that click does not select the row. {@code copyMenu} adds the right-click Copy items.
     */
    public static <T> TableCell<T, String> sellerCell(java.util.function.Consumer<String> onNameClick, boolean withCopyMenu) {
        return sellerCell(onNameClick, withCopyMenu, null);
    }

    /**
     * As above, plus (when {@code recordOf} is given) a small dot left of the tag for your own record with
     * that seller: green all completed, amber something refunded, red something punished; none if no
     * finished swaps. The hover then also says what happened.
     */
    public static <T> TableCell<T, String> sellerCell(java.util.function.Consumer<String> onNameClick, boolean withCopyMenu,
                                                      java.util.function.Function<String, swap.model.SellerRecord> recordOf) {
        return new TableCell<>() {
            private final javafx.scene.shape.Circle dot = new javafx.scene.shape.Circle(4);
            private final Label tag = new Label();
            private final Label name = new Label();
            // The tag sits at the right edge of the column, so tags line up; a long name is cut with "…" before it.
            private final javafx.scene.layout.Region gap = new javafx.scene.layout.Region();
            // The dot and tag sit together (5 px apart) and the name keeps 8 px from them; the gap only takes
            // what is left, so a cut name ends close to its tag.
            private final HBox marks = new HBox(5, dot, tag);
            private final HBox box = new HBox(0, name, gap, marks);
            {
                box.setAlignment(Pos.CENTER_LEFT);
                marks.setAlignment(Pos.CENTER_LEFT);
                marks.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
                HBox.setMargin(marks, new javafx.geometry.Insets(0, 0, 0, 8));
                HBox.setHgrow(gap, javafx.scene.layout.Priority.ALWAYS);
                name.getStyleClass().add("seller-name");
                name.setMinWidth(0);
                // A name that does not fit shows its start and is cut at the end with "…".
                name.setTextOverrun(javafx.scene.control.OverrunStyle.ELLIPSIS);
                tag.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
                dot.setVisible(false);
                // In a table that shows records, every row keeps the dot's space (shown or not), so all names
                // are cut at the same width; elsewhere (History) there is no dot and no space for one.
                dot.setManaged(recordOf != null);
                if (onNameClick != null) {
                    name.getStyleClass().add("seller-name-link");
                    name.setCursor(javafx.scene.Cursor.HAND);
                    // Handled here and consumed, so the click does not also select the row.
                    name.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_PRESSED, event -> {
                        if (event.getButton() == javafx.scene.input.MouseButton.PRIMARY && getItem() != null && !getItem().isEmpty()) {
                            event.consume();
                            onNameClick.accept(getItem());
                        }
                    });
                }
            }

            @Override
            protected void updateItem(String multiaddr, boolean empty) {
                super.updateItem(multiaddr, empty);
                if (empty || multiaddr == null || multiaddr.isEmpty()) {
                    setGraphic(null);
                    setTooltip(null);
                    setContextMenu(null);
                    setText(empty ? null : "-");
                    return;
                }
                if (withCopyMenu) {
                    setContextMenu(copyMenu(multiaddr));
                }
                SellerDisplay.Kind kind = SellerDisplay.kind(multiaddr);
                tag.setText(kind.tag);
                tag.getStyleClass().setAll("label", "seller-tag", "seller-tag-" + kind.tag);
                name.setText(SellerDisplay.shortName(multiaddr));
                setText(null);
                setGraphic(box);
                String hover = onNameClick == null ? multiaddr : multiaddr + "\nClick the name to show only swaps with this seller";
                if (recordOf != null) {
                    // A colour for your finished swaps with this seller, hollow grey for attempts that never got
                    // going, nothing for a seller you have never tried (its space stays, so names line up).
                    swap.model.SellerRecord record = recordOf.apply(multiaddr);
                    swap.model.SellerRecord.Mark mark = record == null ? null : record.mark();
                    dot.setVisible(mark != null);
                    if (mark == null) {
                        // no dot
                    } else if (mark == swap.model.SellerRecord.Mark.NONE) {
                        dot.setFill(javafx.scene.paint.Color.TRANSPARENT);
                        dot.setStroke(javafx.scene.paint.Color.web("#727272"));
                        dot.setStrokeWidth(1.2);
                    } else {
                        dot.setStroke(null);
                        dot.setFill(javafx.scene.paint.Color.web(switch (mark) {
                            case GOOD -> "#7fc98f";
                            case REFUNDED -> "#e0a44a";
                            default -> "#c0201a";
                        }));
                    }
                    if (record != null && !record.parts().isEmpty()) {
                        // Address first, then your history as coloured counts.
                        HBox history = new HBox();
                        java.util.List<String[]> parts = record.parts();
                        for (int i = 0; i < parts.size(); i++) {
                            if (i > 0) {
                                Label separator = new Label(" · ");
                                separator.setStyle("-fx-text-fill: #727272;");
                                history.getChildren().add(separator);
                            }
                            Label part = new Label(parts.get(i)[0]);
                            part.setStyle("-fx-text-fill: " + parts.get(i)[1] + ";");
                            history.getChildren().add(part);
                        }
                        Tooltip tip = new Tooltip();
                        tip.setGraphic(new javafx.scene.layout.VBox(2, new Label(hover), history));
                        setTooltip(tip);
                        return;
                    }
                }
                setTooltip(new Tooltip(hover));
            }
        };
    }

    /** Right-click on a seller: copy its full address (what the Monero Seller field takes) or its name. */
    public static javafx.scene.control.ContextMenu copyMenu(String multiaddr) {
        javafx.scene.control.MenuItem address = new javafx.scene.control.MenuItem("Copy address");
        address.setOnAction(event -> copy(multiaddr));
        javafx.scene.control.MenuItem name = new javafx.scene.control.MenuItem("Copy name");
        name.setOnAction(event -> copy(SellerDisplay.shortName(multiaddr)));
        return new javafx.scene.control.ContextMenu(address, name);
    }

    public static void copy(String text) {
        javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
        content.putString(text);
        javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
    }

    static int compareNumbers(String left, String right) {
        return Double.compare(firstNumber(left), firstNumber(right));
    }

    private static double firstNumber(String text) {
        if (text == null) {
            return Double.NEGATIVE_INFINITY;
        }
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("[+-]?\\d+(?:\\.\\d+)?").matcher(text);
        return matcher.find() ? Double.parseDouble(matcher.group()) : Double.NEGATIVE_INFINITY;
    }
}
