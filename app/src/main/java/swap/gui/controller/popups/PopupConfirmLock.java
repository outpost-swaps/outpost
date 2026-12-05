package swap.gui.controller.popups;

import java.util.function.Consumer;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.util.Duration;
import swap.gui.GUISwap;
import swap.model.LockApproval;

/**
 * The last confirmation before the swap commits to locking Bitcoin (0.1.1 #3). "Lock BTC" is the
 * default button (Enter locks, owner's choice); Escape, closing the window or letting the countdown
 * run out declines. The answer is reported exactly once.
 */
public class PopupConfirmLock {
    @FXML private Label titleText;
    @FXML private Label subtitleText;
    @FXML private Label lockText;
    @FXML private Label receiveText;
    @FXML private Label priceText;
    @FXML private Label sellerText;
    @FXML private Label noteText;
    @FXML private Button declineButton;
    @FXML private Button acceptButton;

    private Consumer<Boolean> onAnswer;
    private boolean answered;
    private Timeline countdown;

    /** Shows the confirmation without blocking; {@code onAnswer} gets true only for "Lock BTC". */
    public static void show(Stage owner, LockApproval offer, Consumer<Boolean> onAnswer) {
        try {
            FXMLLoader loader = new FXMLLoader(GUISwap.class.getResource("/popups/popup-confirm-lock.fxml"));
            Parent root = loader.load();
            Stage stage = new Stage();
            if (owner != null) {
                stage.initOwner(owner);
                stage.initModality(Modality.WINDOW_MODAL);
            }
            stage.setTitle(LockApproval.title());
            Scene scene = new Scene(root, 640, 400, Color.web("#0e0e0e"));
            GUISwap.applyTheme(scene);
            stage.setScene(scene);

            PopupConfirmLock controller = loader.getController();
            controller.fill(offer, onAnswer);
            stage.setOnHidden(event -> controller.answer(false));
            stage.setAlwaysOnTop(true);
            stage.show();
            Platform.runLater(controller.acceptButton::requestFocus);
            controller.startCountdown(offer.timeoutSecs);
        } catch (Exception e) {
            e.printStackTrace();
            onAnswer.accept(false);
        }
    }

    void fill(LockApproval offer, Consumer<Boolean> onAnswer) {
        this.onAnswer = onAnswer;
        titleText.setText(LockApproval.title());
        subtitleText.setText(LockApproval.subtitle());
        lockText.setText(offer.youLock());
        receiveText.setText(offer.youReceive());
        priceText.setText(offer.price());
        sellerText.setText(offer.sellerShort());
        noteText.setText(offer.note());
        declineButton.setText(LockApproval.declineLabel());
        acceptButton.setText(LockApproval.acceptLabel(offer.timeoutSecs));
    }

    private void startCountdown(int seconds) {
        int[] left = {seconds};
        countdown = new Timeline(new KeyFrame(Duration.seconds(1), event -> {
            left[0]--;
            if (left[0] <= 0) {
                close(false);
            } else {
                acceptButton.setText(LockApproval.acceptLabel(left[0]));
            }
        }));
        countdown.setCycleCount(seconds);
        countdown.play();
    }

    @FXML
    private void onDecline() {
        close(false);
    }

    @FXML
    private void onAccept() {
        close(true);
    }

    private void close(boolean approved) {
        answer(approved);
        ((Stage) acceptButton.getScene().getWindow()).close();
    }

    private void answer(boolean approved) {
        if (answered) {
            return;
        }
        answered = true;
        if (countdown != null) {
            countdown.stop();
        }
        if (onAnswer != null) {
            onAnswer.accept(approved);
        }
    }
}
