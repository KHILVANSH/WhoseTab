package com.khilvansh.whosetab;

import android.animation.ObjectAnimator;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Shared binder for the compact bottom-right Quick-Add card used by both
 * QuickAddPopupActivity and PaymentOverlayManager.
 */
public class QuickAddCardBinder {

    private static final String TAG = "WhoseTab";
    private static final long AUTO_HIDE_MS = 8500L;

    private static final Set<String> KNOWN_COMMERCIAL_MERCHANTS = new HashSet<>(Arrays.asList(
        "amazon", "amazonpay", "amazonindia", "amazonseller", "flipkart", "myntra",
        "meesho", "ajio", "nykaa", "swiggy", "zomato", "blinkit", "zepto", "instamart",
        "bigbasket", "uber", "ola", "rapido", "irctc", "paytm", "googlepay", "phonepe",
        "paytmmoney", "merchant", "someone"
    ));

    private static final Set<String> GENERIC_ALIAS_TOKENS = new HashSet<>(Arrays.asList(
        "pay", "upi", "bank", "hdfc", "sbi", "icici", "axis", "kotak", "paytm",
        "amazon", "merchant", "payment", "transfer", "india", "limited", "ltd", "pvt"
    ));

    public interface DismissCallback {
        void onDismissRequested();
    }

    private static void animateOutAndDismiss(Context context, View root, boolean slideLeft, DismissCallback onDismiss) {
        if (root == null) {
            if (onDismiss != null) onDismiss.onDismissRequested();
            return;
        }
        float distance = root.getWidth() > 0 ? root.getWidth() + dpToPx(context, 28) : dpToPx(context, 340);
        float targetX = slideLeft ? -distance : distance;
        root.animate().cancel();
        root.animate()
            .translationX(targetX)
            .alpha(0f)
            .setDuration(190L)
            .setInterpolator(new AccelerateInterpolator())
            .withEndAction(() -> {
                if (onDismiss != null) onDismiss.onDismissRequested();
            })
            .start();
    }

    private static String shortChipName(String fullName) {
        if (fullName == null) return "Tab";
        String cleaned = fullName.replaceAll("\\s*\\([^)]*\\)", " ").replaceAll("\\s+", " ").trim();
        if (cleaned.isEmpty()) cleaned = fullName.trim();
        String[] parts = cleaned.split("\\s+");
        String first = parts[0];
        if (first.length() > 14) return first.substring(0, 13) + ".";
        return first;
    }

    public static void bind(Context context, View root, JSONObject data, DismissCallback onDismiss) {
        if (context == null || root == null || data == null) return;

        root.animate().cancel();
        root.setTranslationX(dpToPx(context, 48));
        root.setAlpha(0f);
        root.animate()
            .translationX(0f)
            .alpha(1f)
            .setDuration(200L)
            .setInterpolator(new DecelerateInterpolator())
            .start();

        View timerTrack = root.findViewById(R.id.overlayTimerTrack);
        View timerFill = root.findViewById(R.id.overlayTimerFill);
        final ObjectAnimator[] timerAnim = new ObjectAnimator[] { null };
        final AtomicBoolean dismissedFlag = new AtomicBoolean(false);
        final Handler timerHandler = new Handler(Looper.getMainLooper());
        final long[] countdownRemainingMs = new long[] { AUTO_HIDE_MS };
        final long[] countdownLastStartAt = new long[] { android.os.SystemClock.elapsedRealtime() };
        final boolean[] isLockedPaused = new boolean[] { false };
        final boolean[] isDragging = new boolean[] { false };

        final android.content.BroadcastReceiver[] lockReceiverRef = new android.content.BroadcastReceiver[] { null };
        final AtomicBoolean receiverRegistered = new AtomicBoolean(false);
        final Context appCtx = context.getApplicationContext();

        final Runnable unregisterLockReceiver = () -> {
            if (receiverRegistered.compareAndSet(true, false) && lockReceiverRef[0] != null) {
                try {
                    appCtx.unregisterReceiver(lockReceiverRef[0]);
                } catch (Exception ignored) {}
                lockReceiverRef[0] = null;
            }
        };

        final Runnable hideTask = () -> {
            if (dismissedFlag.compareAndSet(false, true)) {
                unregisterLockReceiver.run();
                if (timerAnim[0] != null) timerAnim[0].cancel();
                animateOutAndDismiss(context, root, false, onDismiss);
            }
        };

        final Runnable startBarFromCurrent = () -> {
            if (dismissedFlag.get() || timerFill == null || timerTrack == null) return;
            timerFill.post(() -> {
                if (dismissedFlag.get() || isLockedPaused[0]) return;
                if (timerAnim[0] != null) timerAnim[0].cancel();
                float w = timerTrack.getWidth();
                if (w > 0) timerFill.setPivotX(w);
                float curScale = Math.max(0.05f, Math.min(1f, countdownRemainingMs[0] / (float) AUTO_HIDE_MS));
                timerFill.setScaleX(curScale);
                ObjectAnimator anim = ObjectAnimator.ofFloat(timerFill, "scaleX", curScale, 0f);
                anim.setDuration(Math.max(500L, countdownRemainingMs[0]));
                anim.setInterpolator(new LinearInterpolator());
                anim.start();
                timerAnim[0] = anim;
            });
        };

        final Runnable pauseForLock = () -> {
            if (dismissedFlag.get() || isLockedPaused[0]) return;
            isLockedPaused[0] = true;
            long elapsed = Math.max(0L, android.os.SystemClock.elapsedRealtime() - countdownLastStartAt[0]);
            countdownRemainingMs[0] = Math.max(1500L, countdownRemainingMs[0] - elapsed);
            timerHandler.removeCallbacks(hideTask);
            if (timerAnim[0] != null) {
                timerAnim[0].cancel();
                timerAnim[0] = null;
            }
            if (timerFill != null && timerTrack != null) {
                float w = timerTrack.getWidth();
                if (w > 0) timerFill.setPivotX(w);
                float frozenScale = Math.max(0.05f, Math.min(1f, countdownRemainingMs[0] / (float) AUTO_HIDE_MS));
                timerFill.setScaleX(frozenScale);
            }
        };

        final Runnable resumeAfterUnlock = () -> {
            if (dismissedFlag.get() || !isLockedPaused[0] || isDragging[0] || isDeviceLockedOrScreenOff(appCtx)) return;
            isLockedPaused[0] = false;
            countdownLastStartAt[0] = android.os.SystemClock.elapsedRealtime();
            timerHandler.removeCallbacks(hideTask);
            timerHandler.postDelayed(hideTask, countdownRemainingMs[0]);
            startBarFromCurrent.run();
        };

        final Runnable startCountdown = () -> {
            if (dismissedFlag.get()) return;
            countdownRemainingMs[0] = AUTO_HIDE_MS;
            if (isDeviceLockedOrScreenOff(appCtx)) {
                isLockedPaused[0] = true;
                if (timerFill != null) timerFill.setScaleX(1f);
                return;
            }
            isLockedPaused[0] = false;
            countdownLastStartAt[0] = android.os.SystemClock.elapsedRealtime();
            timerHandler.removeCallbacks(hideTask);
            timerHandler.postDelayed(hideTask, countdownRemainingMs[0]);
            startBarFromCurrent.run();
        };

        // Gentle extension ONLY on deliberate chip toggle (never resets bar backwards to 100%, and never fires on nearby/card touches)
        final Runnable nudgeRemainingOnChipAction = () -> {
            if (dismissedFlag.get() || isLockedPaused[0]) return;
            long elapsed = Math.max(0L, android.os.SystemClock.elapsedRealtime() - countdownLastStartAt[0]);
            long currentRem = Math.max(0L, countdownRemainingMs[0] - elapsed);
            if (currentRem < 4500L) {
                float curScale = timerFill != null
                    ? Math.max(0.05f, Math.min(1f, timerFill.getScaleX()))
                    : Math.max(0.05f, Math.min(1f, currentRem / (float) AUTO_HIDE_MS));
                countdownRemainingMs[0] = 4500L;
                countdownLastStartAt[0] = android.os.SystemClock.elapsedRealtime();
                timerHandler.removeCallbacks(hideTask);
                timerHandler.postDelayed(hideTask, 4500L);
                if (timerFill != null && timerTrack != null) {
                    if (timerAnim[0] != null) timerAnim[0].cancel();
                    float w = timerTrack.getWidth();
                    if (w > 0) timerFill.setPivotX(w);
                    ObjectAnimator anim = ObjectAnimator.ofFloat(timerFill, "scaleX", curScale, 0f);
                    anim.setDuration(4500L);
                    anim.setInterpolator(new LinearInterpolator());
                    anim.start();
                    timerAnim[0] = anim;
                }
            }
        };

        lockReceiverRef[0] = new android.content.BroadcastReceiver() {
            @Override
            public void onReceive(Context ctx, Intent intent) {
                if (intent == null || dismissedFlag.get()) return;
                String action = intent.getAction();
                if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                    timerHandler.post(pauseForLock);
                } else if (Intent.ACTION_USER_PRESENT.equals(action)) {
                    timerHandler.postDelayed(resumeAfterUnlock, 180L);
                } else if (Intent.ACTION_SCREEN_ON.equals(action)) {
                    timerHandler.postDelayed(resumeAfterUnlock, 240L);
                }
            }
        };
        try {
            android.content.IntentFilter lockFilter = new android.content.IntentFilter();
            lockFilter.addAction(Intent.ACTION_SCREEN_OFF);
            lockFilter.addAction(Intent.ACTION_USER_PRESENT);
            lockFilter.addAction(Intent.ACTION_SCREEN_ON);
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                appCtx.registerReceiver(lockReceiverRef[0], lockFilter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                appCtx.registerReceiver(lockReceiverRef[0], lockFilter);
            }
            receiverRegistered.set(true);
        } catch (Exception e) {
            Log.w(TAG, "Lock receiver registration skipped: " + e.getMessage());
        }

        startCountdown.run();

        String type = data.optString("type", "expense");
        double amount = data.optDouble("amount", 0.0);
        boolean isRepayment = "repayment".equals(type);
        String counterparty = (isRepayment
            ? data.optString("sender", "Someone")
            : data.optString("recipient", "Merchant")).replaceAll("\\s+", " ").trim();
        String counterpartyHandle = data.optString("counterpartyHandle", "");

        TextView titleTv = root.findViewById(R.id.overlayTitle);
        TextView subtitleTv = root.findViewById(R.id.overlaySubtitle);
        TextView closeBtn = root.findViewById(R.id.overlayCloseBtn);
        LinearLayout contactsContainer = root.findViewById(R.id.overlayContactsContainer);
        TextView sectionLabel = root.findViewById(R.id.overlaySectionLabel);
        LinearLayout chipsList = root.findViewById(R.id.overlayChipsList);
        TextView includeMeChip = root.findViewById(R.id.overlayIncludeMeChip);
        TextView openAppBtn = root.findViewById(R.id.overlayOpenAppBtn);
        TextView quickAddBtn = root.findViewById(R.id.overlayQuickAddBtn);

        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {}
            @Override
            public void onViewDetachedFromWindow(View v) {
                unregisterLockReceiver.run();
                if (timerAnim[0] != null) timerAnim[0].cancel();
                timerHandler.removeCallbacksAndMessages(null);
            }
        });

        if (isRepayment) {
            titleTv.setText(String.format(Locale.US, "Received ₹%.2f", amount));
            titleTv.setTextColor(Color.parseColor("#34D399"));
            subtitleTv.setText("From " + counterparty);
            if (sectionLabel != null) sectionLabel.setText("ADD TO REPAID BALANCE");
            if (includeMeChip != null) includeMeChip.setVisibility(View.GONE);
            openAppBtn.setText("Review");
            if (timerFill != null) timerFill.setBackgroundColor(Color.parseColor("#34D399"));
        } else {
            titleTv.setText(String.format(Locale.US, "Paid ₹%.2f", amount));
            titleTv.setTextColor(Color.parseColor("#FFFFFF"));
            subtitleTv.setText(counterparty);
            if (sectionLabel != null) sectionLabel.setText("CONTACTS OR PERSONAL BUDGET");
            if (includeMeChip != null) includeMeChip.setVisibility(View.VISIBLE);
            openAppBtn.setText("Edit");
            if (timerFill != null) timerFill.setBackgroundColor(Color.parseColor("#3B82F6"));
        }

        final Set<String> selectedPersonIds = new LinkedHashSet<>();
        final List<JSONObject> contactObjects = new ArrayList<>();
        final List<TextView> contactChipViews = new ArrayList<>();
        final boolean[] includeMe = new boolean[] { false };

        JSONArray synced = PaymentDataStore.getSyncedContacts(context);
        String matchedId = findBestContactMatch(synced, counterparty, counterpartyHandle);
        if (synced.length() == 0) {
            contactsContainer.setVisibility(View.GONE);
            updateQuickActionLabel(quickAddBtn, isRepayment, amount, includeMe[0], selectedPersonIds, contactObjects);
        } else {
            contactsContainer.setVisibility(View.VISIBLE);
            chipsList.removeAllViews();
            for (int i = 0; i < synced.length(); i++) {
                JSONObject p = synced.optJSONObject(i);
                if (p == null) continue;
                String id = p.optString("id", "");
                String name = p.optString("name", "");
                if (id.isEmpty() || name.isEmpty()) continue;
                contactObjects.add(p);

                TextView chip = new TextView(context);
                chip.setText(shortChipName(name));
                chip.setTextSize(12);
                chip.setBackgroundResource(R.drawable.overlay_chip_bg);
                chip.setGravity(Gravity.CENTER);
                int hPad = dpToPx(context, 12);
                chip.setPadding(hPad, 0, hPad, 0);

                boolean isPreselected = id.equals(matchedId);
                if (isPreselected) {
                    selectedPersonIds.add(id);
                    chip.setSelected(true);
                    chip.setTextColor(Color.parseColor("#FFFFFF"));
                } else {
                    chip.setSelected(false);
                    chip.setTextColor(Color.parseColor("#E4E4E7"));
                }

                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    dpToPx(context, 32)
                );
                lp.setMarginEnd(dpToPx(context, 6));
                chip.setLayoutParams(lp);
                contactChipViews.add(chip);

                chip.setOnClickListener(v -> {
                    nudgeRemainingOnChipAction.run();
                    if (isRepayment) {
                        boolean wasSelected = selectedPersonIds.contains(id);
                        selectedPersonIds.clear();
                        for (TextView cv : contactChipViews) {
                            cv.setSelected(false);
                            cv.setTextColor(Color.parseColor("#E4E4E7"));
                        }
                        if (!wasSelected) {
                            selectedPersonIds.add(id);
                            chip.setSelected(true);
                            chip.setTextColor(Color.parseColor("#FFFFFF"));
                        }
                    } else {
                        if (selectedPersonIds.contains(id)) {
                            selectedPersonIds.remove(id);
                            chip.setSelected(false);
                            chip.setTextColor(Color.parseColor("#E4E4E7"));
                        } else {
                            selectedPersonIds.add(id);
                            chip.setSelected(true);
                            chip.setTextColor(Color.parseColor("#FFFFFF"));
                        }
                    }
                    updateQuickActionLabel(quickAddBtn, isRepayment, amount, includeMe[0], selectedPersonIds, contactObjects);
                });

                chipsList.addView(chip);
            }

            updateQuickActionLabel(quickAddBtn, isRepayment, amount, includeMe[0], selectedPersonIds, contactObjects);

            if (includeMeChip != null && !isRepayment) {
                includeMeChip.setOnClickListener(v -> {
                    nudgeRemainingOnChipAction.run();
                    includeMe[0] = !includeMe[0];
                    includeMeChip.setSelected(includeMe[0]);
                    includeMeChip.setTextColor(Color.parseColor(includeMe[0] ? "#FFFFFF" : "#D4D4D8"));
                    updateQuickActionLabel(quickAddBtn, false, amount, includeMe[0], selectedPersonIds, contactObjects);
                });
            }
        }

        closeBtn.setOnClickListener(v -> {
            if (!dismissedFlag.compareAndSet(false, true)) return;
            if (timerAnim[0] != null) timerAnim[0].cancel();
            timerHandler.removeCallbacksAndMessages(null);
            dismissPayment(context, data, isRepayment);
            animateOutAndDismiss(context, root, false, onDismiss);
        });

        openAppBtn.setOnClickListener(v -> {
            if (!dismissedFlag.compareAndSet(false, true)) return;
            if (timerAnim[0] != null) timerAnim[0].cancel();
            timerHandler.removeCallbacksAndMessages(null);
            if (onDismiss != null) onDismiss.onDismissRequested();
            launchMainAppWithData(context, data, isRepayment);
        });

        quickAddBtn.setOnClickListener(v -> {
            if (isRepayment) {
                if (selectedPersonIds.isEmpty()) {
                    if (!dismissedFlag.compareAndSet(false, true)) return;
                    if (timerAnim[0] != null) timerAnim[0].cancel();
                    timerHandler.removeCallbacksAndMessages(null);
                    if (onDismiss != null) onDismiss.onDismissRequested();
                    launchMainAppWithData(context, data, true);
                    return;
                }
                if (!dismissedFlag.compareAndSet(false, true)) return;
                if (timerAnim[0] != null) timerAnim[0].cancel();
                timerHandler.removeCallbacksAndMessages(null);

                String pid = selectedPersonIds.iterator().next();
                String personName = findNameById(contactObjects, pid);
                try {
                    JSONObject settleObj = new JSONObject();
                    settleObj.put("id", "s_" + System.currentTimeMillis());
                    settleObj.put("direction", "received");
                    settleObj.put("fromPersonId", pid);
                    settleObj.put("toPersonId", "me");
                    settleObj.put("amount", amount);
                    settleObj.put("paymentSource", "Paytm / UPI");
                    settleObj.put("notes", "Repayment from " + counterparty);
                    settleObj.put("timestamp", System.currentTimeMillis());

                    PaymentDataStore.addQueuedQuickSettlement(context, settleObj);
                    dismissPayment(context, data, true);
                    MainActivity.notifyQuickExpensesUpdated();

                    Toast.makeText(
                        context,
                        String.format(Locale.US, "Added ₹%.2f to %s repaid balance", amount, shortChipName(personName)),
                        Toast.LENGTH_SHORT
                    ).show();
                } catch (Exception e) {
                    Log.e(TAG, "Error queueing quick settlement", e);
                }
                animateOutAndDismiss(context, root, false, onDismiss);
                return;
            }

            if (!dismissedFlag.compareAndSet(false, true)) return;
            if (timerAnim[0] != null) timerAnim[0].cancel();
            timerHandler.removeCallbacksAndMessages(null);

            try {
                boolean isPersonal = selectedPersonIds.isEmpty();
                JSONArray splits = new JSONArray();
                List<String> chosenNames = new ArrayList<>();
                double myShare = 0.0;
                String entryKind = "personal";
                String splitType = "Personal";

                if (isPersonal) {
                    myShare = amount;
                } else {
                    int numPeople = selectedPersonIds.size();
                    int divisor = includeMe[0] ? (numPeople + 1) : numPeople;
                    long totalCents = Math.round(amount * 100);
                    long perCents = Math.floorDiv(totalCents, divisor);
                    long remainderCents = totalCents - (perCents * divisor);

                    myShare = includeMe[0] ? (perCents / 100.0) : 0.0;
                    entryKind = includeMe[0] ? "split" : "lent";
                    splitType = includeMe[0] ? "EqualSplit" : "BoughtForPerson";

                    int idx = 0;
                    for (String pid : selectedPersonIds) {
                        long cents = perCents + (idx < remainderCents ? 1 : 0);
                        JSONObject splitObj = new JSONObject();
                        splitObj.put("personId", pid);
                        splitObj.put("amountOwed", cents / 100.0);
                        splits.put(splitObj);
                        idx++;
                        chosenNames.add(shortChipName(findNameById(contactObjects, pid)));
                    }
                }

                JSONObject expenseObj = new JSONObject();
                expenseObj.put("id", "e_" + System.currentTimeMillis());
                expenseObj.put("title", counterparty);
                expenseObj.put("counterpartyName", counterparty);
                expenseObj.put("counterpartyHandle", counterpartyHandle);
                expenseObj.put("entryKind", entryKind);
                expenseObj.put("totalAmount", amount);
                expenseObj.put("paidById", "me");
                expenseObj.put("splitType", splitType);
                expenseObj.put("splits", splits);
                expenseObj.put("category", data.optString("suggestedCategory", "General"));
                expenseObj.put("paymentSource", "Paytm");
                expenseObj.put("myShare", myShare);
                expenseObj.put("rawText", data.optString("rawText", ""));
                expenseObj.put("timestamp", System.currentTimeMillis());

                PaymentDataStore.addQueuedQuickExpense(context, expenseObj);
                dismissPayment(context, data, false);
                MainActivity.notifyQuickExpensesUpdated();

                String toastMsg = isPersonal
                    ? String.format(Locale.US, "Saved ₹%.2f to My Budget", amount)
                    : String.format(Locale.US, "Added ₹%.2f (%s)", amount, android.text.TextUtils.join(", ", chosenNames));
                Toast.makeText(context, toastMsg, Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Log.e(TAG, "Error queueing quick expense", e);
            }

            animateOutAndDismiss(context, root, false, onDismiss);
        });

        // Horizontal swipe-to-dismiss ONLY: zero timer reset on touch or accidental tap
        final float[] downX = new float[1];
        root.setOnTouchListener((v, event) -> {
            if (dismissedFlag.get()) return false;
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                downX[0] = event.getRawX();
                isDragging[0] = false;
            } else if (action == MotionEvent.ACTION_MOVE) {
                float dx = event.getRawX() - downX[0];
                if (Math.abs(dx) > dpToPx(context, 10)) {
                    if (!isDragging[0]) {
                        isDragging[0] = true;
                        long elapsed = Math.max(0L, android.os.SystemClock.elapsedRealtime() - countdownLastStartAt[0]);
                        countdownRemainingMs[0] = Math.max(1500L, countdownRemainingMs[0] - elapsed);
                        timerHandler.removeCallbacks(hideTask);
                        if (timerAnim[0] != null) timerAnim[0].pause();
                    }
                    root.setTranslationX(dx);
                    float progress = Math.min(1f, Math.abs(dx) / dpToPx(context, 180));
                    root.setAlpha(Math.max(0.25f, 1f - progress * 0.7f));
                }
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                float dx = event.getRawX() - downX[0];
                if (isDragging[0] && Math.abs(dx) > dpToPx(context, 75)) {
                    if (dismissedFlag.compareAndSet(false, true)) {
                        unregisterLockReceiver.run();
                        if (timerAnim[0] != null) timerAnim[0].cancel();
                        timerHandler.removeCallbacksAndMessages(null);
                        dismissPayment(context, data, isRepayment);
                        animateOutAndDismiss(context, root, dx < 0, onDismiss);
                    }
                    return true;
                } else if (isDragging[0]) {
                    isDragging[0] = false;
                    root.animate().translationX(0f).alpha(1f).setDuration(150L).setInterpolator(new DecelerateInterpolator()).start();
                    if (!isLockedPaused[0]) {
                        countdownLastStartAt[0] = android.os.SystemClock.elapsedRealtime();
                        timerHandler.removeCallbacks(hideTask);
                        timerHandler.postDelayed(hideTask, countdownRemainingMs[0]);
                        if (timerAnim[0] != null) timerAnim[0].resume();
                    }
                }
            }
            return false;
        });
    }

    private static boolean isDeviceLockedOrScreenOff(Context context) {
        if (context == null) return false;
        android.os.PowerManager pm = (android.os.PowerManager) context.getSystemService(Context.POWER_SERVICE);
        if (pm != null && !pm.isInteractive()) {
            return true;
        }
        android.app.KeyguardManager km = (android.app.KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE);
        return km != null && km.isKeyguardLocked();
    }

    private static String findNameById(List<JSONObject> contacts, String pid) {
        for (JSONObject c : contacts) {
            if (pid != null && pid.equals(c.optString("id"))) {
                return c.optString("name", "Tab");
            }
        }
        return "Tab";
    }

    private static String findBestContactMatch(JSONArray contacts, String rawCounterparty, String rawHandle) {
        if (contacts == null || contacts.length() == 0) return null;
        String cp = rawCounterparty != null ? rawCounterparty.trim() : "";
        String handle = rawHandle != null ? rawHandle.trim() : "";
        String combinedRaw = (cp + " " + handle).trim().toLowerCase(Locale.US);
        String cleanCp = cp.toLowerCase(Locale.US).replaceAll("[^a-z0-9]", "");
        String cleanHandle = handle.toLowerCase(Locale.US).replaceAll("[^a-z0-9]", "");

        String handleDigits = handle.replaceAll("[^0-9]", "");
        if (handleDigits.length() >= 10) {
            String last10 = handleDigits.substring(handleDigits.length() - 10);
            for (int i = 0; i < contacts.length(); i++) {
                JSONObject c = contacts.optJSONObject(i);
                if (c == null) continue;
                String phoneDigits = c.optString("phone", "").replaceAll("[^0-9]", "");
                if (phoneDigits.length() >= 10 && phoneDigits.endsWith(last10)) {
                    return c.optString("id", "");
                }
            }
        }

        if (handle.startsWith("*") || combinedRaw.contains("@")) {
            java.util.regex.Matcher m4 = java.util.regex.Pattern.compile("\\*?([0-9]{4})@").matcher(combinedRaw);
            if (m4.find()) {
                String tail4 = m4.group(1);
                String uniqueMatchId = null;
                int matches = 0;
                for (int i = 0; i < contacts.length(); i++) {
                    JSONObject c = contacts.optJSONObject(i);
                    if (c == null) continue;
                    String phoneDigits = c.optString("phone", "").replaceAll("[^0-9]", "");
                    if (phoneDigits.endsWith(tail4)) {
                        uniqueMatchId = c.optString("id", "");
                        matches++;
                    }
                }
                if (matches == 1) return uniqueMatchId;
            }
        }

        for (int i = 0; i < contacts.length(); i++) {
            JSONObject c = contacts.optJSONObject(i);
            if (c == null) continue;
            String upi = c.optString("upi", "").toLowerCase(Locale.US).trim();
            if (upi.length() >= 5 && (combinedRaw.contains(upi) || (!handle.isEmpty() && upi.equalsIgnoreCase(handle)))) {
                return c.optString("id", "");
            }
        }

        if (KNOWN_COMMERCIAL_MERCHANTS.contains(cleanCp)) {
            return null;
        }

        for (int i = 0; i < contacts.length(); i++) {
            JSONObject c = contacts.optJSONObject(i);
            if (c == null) continue;
            JSONArray aliases = c.optJSONArray("aliases");
            if (aliases == null) continue;
            for (int j = 0; j < aliases.length(); j++) {
                String alias = aliases.optString(j, "").trim().toLowerCase(Locale.US);
                String cleanAlias = alias.replaceAll("[^a-z0-9]", "");
                if (cleanAlias.length() < 4 || GENERIC_ALIAS_TOKENS.contains(cleanAlias) || KNOWN_COMMERCIAL_MERCHANTS.contains(cleanAlias)) {
                    continue;
                }
                if (cleanAlias.equals(cleanCp) || (!cleanHandle.isEmpty() && cleanAlias.equals(cleanHandle))) {
                    return c.optString("id", "");
                }
            }
        }

        if (cleanCp.length() < 3) return null;
        String phoneticCp = cleanCp.replace("h", "");

        for (int i = 0; i < contacts.length(); i++) {
            JSONObject c = contacts.optJSONObject(i);
            if (c == null) continue;
            String id = c.optString("id", "");
            String name = c.optString("name", "");
            String cleanName = name.toLowerCase(Locale.US).replaceAll("[^a-z0-9]", "");
            if (cleanName.length() < 3) continue;

            if (cleanName.equals(cleanCp)) {
                return id;
            }
            String first = name.toLowerCase(Locale.US).split("\\s+")[0].replaceAll("[^a-z0-9]", "");
            if (first.length() >= 4 && !GENERIC_ALIAS_TOKENS.contains(first) && cleanCp.equals(first)) {
                return id;
            }
            String phoneticName = cleanName.replace("h", "");
            if (phoneticName.length() >= 4 && phoneticName.equals(phoneticCp)) {
                return id;
            }
        }
        return null;
    }

    private static void updateQuickActionLabel(
        TextView btn, boolean isRepayment, double amount, boolean includeMe,
        Set<String> selectedIds, List<JSONObject> contacts
    ) {
        btn.setAlpha(1.0f);
        if (isRepayment) {
            if (selectedIds.isEmpty()) {
                btn.setText("Review in App");
                btn.setAlpha(0.85f);
            } else {
                String name = shortChipName(findNameById(contacts, selectedIds.iterator().next()));
                btn.setText("Credit to " + name);
            }
            return;
        }

        if (selectedIds.isEmpty()) {
            btn.setText(String.format(Locale.US, "My Budget (₹%.0f)", amount));
            return;
        }
        if (selectedIds.size() == 1) {
            String first = shortChipName(findNameById(contacts, selectedIds.iterator().next()));
            if (includeMe) {
                btn.setText(String.format(Locale.US, "Split %s (₹%.0f)", first, amount / 2.0));
            } else {
                btn.setText("Lent to " + first);
            }
            return;
        }
        int divisor = includeMe ? (selectedIds.size() + 1) : selectedIds.size();
        btn.setText(String.format(Locale.US, "Split %d (₹%.0f/ea)", selectedIds.size(), amount / divisor));
    }

    private static void dismissPayment(Context context, JSONObject data, boolean isRepayment) {
        if (isRepayment) {
            PaymentDataStore.markRepaymentDismissed(context, PaymentDataStore.getRepaymentSignature(data));
            PaymentDataStore.clearPendingRepayment(context);
        } else {
            PaymentDataStore.markPaymentDismissed(context, PaymentDataStore.getSignature(data));
            PaymentDataStore.clearPendingPayment(context);
        }
    }

    private static void launchMainAppWithData(Context context, JSONObject data, boolean isRepayment) {
        Intent openIntent = new Intent(context, MainActivity.class);
        if (isRepayment) {
            openIntent.putExtra("paytm_type", "repayment");
            openIntent.putExtra("paytm_amount", data.optDouble("amount", 0.0));
            openIntent.putExtra("paytm_sender", data.optString("sender", "Someone"));
        } else {
            openIntent.putExtra("paytm_amount", data.optDouble("amount", 0.0));
            openIntent.putExtra("paytm_recipient", data.optString("recipient", "Merchant"));
            openIntent.putExtra("paytm_category", data.optString("suggestedCategory", "General"));
            openIntent.putExtra("paytm_txnId", data.optString("txnId", ""));
        }
        openIntent.putExtra("paytm_handle", data.optString("counterpartyHandle", ""));
        openIntent.putExtra("paytm_note", data.optString("rawText", ""));
        openIntent.putExtra("paytm_postTime", data.optLong("postTime", 0L));
        openIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        context.startActivity(openIntent);
    }

    public static int dpToPx(Context context, int dp) {
        DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        return Math.round(dp * metrics.density);
    }
}
