package ma.atlas.tv;

import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.core.view.OneShotPreDrawListener;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.*;
import java.util.function.Consumer;

/** Vertically stacked, independently scrollable artwork shelves. */
final class DemandShelves extends RecyclerView {
  record Shelf(String name, List<OnDemand.Title> titles) {}

  private final Ui ui;
  private final LogoLoader artwork;
  private final Consumer<OnDemand.Title> focus, select;
  private List<Shelf> shelves = Collections.emptyList();

  DemandShelves(
      Context context,
      LogoLoader artwork,
      Consumer<OnDemand.Title> focus,
      Consumer<OnDemand.Title> select) {
    super(context);
    this.ui = new Ui(context);
    this.artwork = artwork;
    this.focus = focus;
    this.select = select;
    setLayoutManager(new LinearLayoutManager(context));
    setItemAnimator(null);
    setClipToPadding(false);
    setPadding(0, 0, 0, ui.dp(14));
    setAdapter(new ShelfAdapter());
  }

  void showTitles(List<OnDemand.Title> titles, OnDemand.Title restore) {
    if (titles.isEmpty()) {
      if (!shelves.isEmpty()) {
        shelves = Collections.emptyList();
        setAdapter(new ShelfAdapter());
      }
      return;
    }
    Map<String, List<OnDemand.Title>> groups = new LinkedHashMap<>();
    for (OnDemand.Title title : titles) {
      String category = title.category().isEmpty() ? "All titles" : title.category();
      groups.computeIfAbsent(category, key -> new ArrayList<>()).add(title);
    }
    List<Shelf> rows = new ArrayList<>();
    for (var group : groups.entrySet()) rows.add(new Shelf(group.getKey(), group.getValue()));
    shelves = rows;
    Adapter<?> adapter = getAdapter();
    if (adapter != null) adapter.notifyDataSetChanged();
    restoreFocus(restore);
  }

  void restoreFocus(OnDemand.Title title) {
    if (shelves.isEmpty()) return;
    int rowIndex = 0, cardIndex = 0;
    if (title != null) {
      String category = title.category().isEmpty() ? "All titles" : title.category();
      for (int row = 0; row < shelves.size(); row++) {
        Shelf shelf = shelves.get(row);
        if (!shelf.name().equals(category)) continue;
        int card = shelf.titles().indexOf(title);
        if (card >= 0) {
          rowIndex = row;
          cardIndex = card;
        }
        break;
      }
    }
    focus.accept(shelves.get(rowIndex).titles().get(cardIndex));
    focusShelf(shelves, rowIndex, cardIndex);
  }

  @Override
  public boolean dispatchKeyEvent(KeyEvent event) {
    int key = event.getKeyCode();
    if (event.getAction() == KeyEvent.ACTION_DOWN
        && (key == KeyEvent.KEYCODE_DPAD_DOWN || key == KeyEvent.KEYCODE_DPAD_UP)) {
      View focused = findFocus();
      ViewHolder rowHolder = focused == null ? null : findContainingViewHolder(focused);
      if (rowHolder instanceof ShelfHolder current) {
        int row = current.getBindingAdapterPosition();
        int target = row + (key == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1);
        if (row != NO_POSITION && target >= 0 && target < shelves.size()) {
          ViewHolder cardHolder = current.cards.findContainingViewHolder(focused);
          int card = cardHolder == null ? 0 : Math.max(0, cardHolder.getBindingAdapterPosition());
          focusShelf(shelves, target, Math.min(card, shelves.get(target).titles().size() - 1));
          return true;
        }
        if (row != NO_POSITION && target >= shelves.size()) return true;
      }
    }
    return super.dispatchKeyEvent(event);
  }

  private void focusShelf(List<Shelf> rows, int row, int card) {
    scrollToPosition(row);
    OneShotPreDrawListener.add(
        this,
        () -> {
          if (shelves != rows || !isShown()) return;
          ShelfHolder holder = (ShelfHolder) findViewHolderForAdapterPosition(row);
          if (holder == null) return;
          ViewHolder visible = holder.cards.findViewHolderForAdapterPosition(card);
          if (visible != null) {
            visible.itemView.requestFocus();
            return;
          }
          holder.cards.scrollToPosition(card);
          OneShotPreDrawListener.add(
              holder.cards,
              () -> {
                if (shelves != rows || !isShown()) return;
                ViewHolder target = holder.cards.findViewHolderForAdapterPosition(card);
                if (target != null) target.itemView.requestFocus();
              });
        });
  }

  private final class ShelfAdapter extends Adapter<ShelfHolder> {
    @Override
    public ShelfHolder onCreateViewHolder(ViewGroup parent, int type) {
      return new ShelfHolder(ui.column());
    }

    @Override
    public void onBindViewHolder(ShelfHolder holder, int position) {
      Shelf shelf = shelves.get(position);
      holder.label.setText(shelf.name());
      holder.adapter.items = shelf.titles();
      holder.adapter.notifyDataSetChanged();
      holder.cards.scrollToPosition(0);
    }

    @Override
    public int getItemCount() {
      return shelves.size();
    }
  }

  private final class ShelfHolder extends ViewHolder {
    final TextView label;
    final RecyclerView cards;
    final CardAdapter adapter = new CardAdapter();

    ShelfHolder(LinearLayout row) {
      super(row);
      row.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
      row.setPadding(0, ui.dp(6), 0, ui.dp(20));
      label = ui.title("", 19);
      label.setSingleLine(true);
      label.setEllipsize(TextUtils.TruncateAt.END);
      androidx.core.view.ViewCompat.setAccessibilityHeading(label, true);
      row.addView(label, new LinearLayout.LayoutParams(-1, -2));
      cards = new RecyclerView(getContext());
      cards.setLayoutManager(new LinearLayoutManager(getContext(), HORIZONTAL, false));
      cards.setItemAnimator(null);
      cards.setAdapter(adapter);
      LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
      params.topMargin = ui.dp(8);
      row.addView(cards, params);
    }
  }

  private final class CardAdapter extends Adapter<CardHolder> {
    List<OnDemand.Title> items = Collections.emptyList();

    @Override
    public CardHolder onCreateViewHolder(ViewGroup parent, int type) {
      return new CardHolder(ui.column());
    }

    @Override
    public void onBindViewHolder(CardHolder holder, int position) {
      OnDemand.Title title = items.get(position);
      holder.label.setText(title.name());
      holder.itemView.setContentDescription(title.name());
      if (!title.artwork().equals(holder.image.getTag()))
        artwork.bind(holder.image, title.artwork(), 384);
      holder.itemView.setOnClickListener(v -> select.accept(title));
      holder.itemView.setOnFocusChangeListener(
          (v, focused) -> {
            holder.style(focused);
            if (focused) focus.accept(title);
          });
      holder.style(holder.itemView.hasFocus());
    }

    @Override
    public int getItemCount() {
      return items.size();
    }
  }

  private final class CardHolder extends ViewHolder {
    final ImageView image;
    final TextView label;
    final FrameLayout poster;

    CardHolder(LinearLayout card) {
      super(card);
      card.setFocusable(true);
      card.setClickable(true);
      RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(ui.dp(114), -2);
      params.setMarginEnd(ui.dp(10));
      card.setLayoutParams(params);
      ui.pad(card, 3, 3);
      card.setClipToOutline(true);
      poster = new FrameLayout(getContext());
      poster.setClipToOutline(true);
      poster.setBackground(ui.background(0xff263538, 8));
      card.addView(poster, new LinearLayout.LayoutParams(-1, ui.dp(162)));
      Ui.Symbol icon = new Ui.Symbol(getContext(), "film");
      icon.color = 0xff98aeaf;
      poster.addView(icon, new FrameLayout.LayoutParams(ui.dp(26), ui.dp(26), Gravity.CENTER));
      image = new ImageView(getContext());
      image.setScaleType(ImageView.ScaleType.CENTER_CROP);
      image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      poster.addView(image, new FrameLayout.LayoutParams(-1, -1));
      label = ui.text("", 13, Ui.TEXT);
      label.setLines(2);
      label.setEllipsize(TextUtils.TruncateAt.END);
      label.setPadding(ui.dp(4), ui.dp(6), ui.dp(4), ui.dp(4));
      card.addView(label, new LinearLayout.LayoutParams(-1, -2));
    }

    void style(boolean focused) {
      poster.setForeground(
          focused ? TvDialog.outlined(ui, android.graphics.Color.TRANSPARENT, Ui.TEXT, 8) : null);
      label.setTextColor(focused ? Ui.TEXT : DemandBackdrop.SECONDARY_TEXT);
    }
  }
}
