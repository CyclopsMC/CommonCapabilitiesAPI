package org.cyclops.commoncapabilities.api.ingredient.storage;

import org.cyclops.commoncapabilities.api.ingredient.IIngredientMatcher;
import org.cyclops.commoncapabilities.api.ingredient.IngredientComponent;
import org.cyclops.commoncapabilities.api.ingredient.IngredientInstanceWrapper;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A reusable implementation of {@link IIngredientComponentStorageChangeEmitter},
 * intended to be used as a delegate by storages.
 *
 * Changes are emitted to listeners immediately,
 * unless they happen between {@link #beginBatch()} and {@link #endBatch()}.
 * In that case, they are coalesced per instance (ignoring quantity) into their net quantity,
 * and emitted as at most one deletion followed by at most one addition when the outermost batch ends.
 *
 * Emitted instances are copies, so callers may modify the instances they pass afterwards.
 * Empty instances and zero quantities are not emitted.
 *
 * Listeners may be added and removed from any thread,
 * but changes must be emitted from one thread at a time.
 *
 * @param <T> The instance type.
 * @param <M> The matching condition parameter, may be Void.
 * @author rubensworks
 */
public class DefaultIngredientComponentStorageChangeEmitter<T, M> implements IIngredientComponentStorageChangeEmitter<T, M> {

    private final IngredientComponent<T, M> component;
    private final CopyOnWriteArrayList<IChangeListener<T, M>> listeners;
    private int batchDepth;
    @Nullable
    private Map<IngredientInstanceWrapper<T, M>, Long> batchQuantities;

    /**
     * @param component The ingredient component, which must have a primary quantifier.
     */
    public DefaultIngredientComponentStorageChangeEmitter(IngredientComponent<T, M> component) {
        if (component.getPrimaryQuantifier() == null) {
            throw new IllegalArgumentException("Change emission requires a primary quantifier on the component type.");
        }
        this.component = component;
        this.listeners = new CopyOnWriteArrayList<>();
    }

    public IngredientComponent<T, M> getComponent() {
        return component;
    }

    @Override
    public void addChangeListener(IChangeListener<T, M> listener) {
        listeners.addIfAbsent(listener);
    }

    @Override
    public void removeChangeListener(IChangeListener<T, M> listener) {
        listeners.remove(listener);
    }

    /**
     * @return If there are listeners. Storages can use this to skip work that is only needed for emission.
     */
    public boolean hasChangeListeners() {
        return !listeners.isEmpty();
    }

    /**
     * Emit an addition of the given instance, with its own quantity.
     * @param instance An instance.
     */
    public void emitAddition(T instance) {
        emitAddition(instance, component.getMatcher().getQuantity(instance));
    }

    /**
     * Emit a deletion of the given instance, with its own quantity.
     * @param instance An instance.
     */
    public void emitDeletion(T instance) {
        emitDeletion(instance, component.getMatcher().getQuantity(instance));
    }

    /**
     * Emit an addition of the given instance with the given quantity.
     * This allows quantities beyond {@link IIngredientMatcher#getMaximumQuantity()}.
     * @param prototype A non-empty instance, its quantity is ignored.
     * @param quantity A non-negative quantity.
     */
    public void emitAddition(T prototype, long quantity) {
        emit(prototype, quantity, Change.ADDITION);
    }

    /**
     * Emit a deletion of the given instance with the given quantity.
     * This allows quantities beyond {@link IIngredientMatcher#getMaximumQuantity()}.
     * @param prototype A non-empty instance, its quantity is ignored.
     * @param quantity A non-negative quantity.
     */
    public void emitDeletion(T prototype, long quantity) {
        emit(prototype, quantity, Change.DELETION);
    }

    /**
     * Start coalescing changes until the matching {@link #endBatch()}.
     * Batches may be nested, in which case changes are only emitted when the outermost batch ends.
     * Callers should end batches in a finally block.
     */
    public void beginBatch() {
        batchDepth++;
    }

    /**
     * End a batch started by {@link #beginBatch()}, and emit coalesced changes if this is the outermost batch.
     * @throws IllegalStateException If no batch was started.
     */
    public void endBatch() {
        if (batchDepth == 0) {
            throw new IllegalStateException("endBatch was called without a matching beginBatch");
        }
        if (--batchDepth == 0 && batchQuantities != null) {
            Map<IngredientInstanceWrapper<T, M>, Long> quantities = batchQuantities;
            batchQuantities = null;
            flush(quantities);
        }
    }

    protected void emit(T prototype, long quantity, Change change) {
        if (quantity < 0) {
            throw new IllegalArgumentException("Change quantities must be non-negative, got " + quantity);
        }
        IIngredientMatcher<T, M> matcher = component.getMatcher();
        if (quantity == 0 || listeners.isEmpty() || matcher.isEmpty(prototype)) {
            return;
        }
        T copy = matcher.copy(prototype);
        if (batchDepth > 0) {
            if (batchQuantities == null) {
                batchQuantities = new HashMap<>();
            }
            long delta = change == Change.ADDITION ? quantity : -quantity;
            IngredientInstanceWrapper<T, M> key = new IngredientInstanceWrapper<>(component, matcher.withQuantity(copy, 1));
            batchQuantities.merge(key, delta, (a, b) -> {
                long sum = Math.addExact(a, b);
                return sum == 0 ? null : sum;
            });
        } else {
            List<T> instances = new ArrayList<>();
            addSplit(instances, copy, quantity);
            notifyListeners(change, instances);
        }
    }

    protected void flush(Map<IngredientInstanceWrapper<T, M>, Long> quantities) {
        List<T> deletions = new ArrayList<>();
        List<T> additions = new ArrayList<>();
        for (Map.Entry<IngredientInstanceWrapper<T, M>, Long> entry : quantities.entrySet()) {
            long quantity = entry.getValue();
            if (quantity < 0) {
                addSplit(deletions, entry.getKey().getInstance(), -quantity);
            } else if (quantity > 0) {
                addSplit(additions, entry.getKey().getInstance(), quantity);
            }
        }
        if (!deletions.isEmpty()) {
            notifyListeners(Change.DELETION, deletions);
        }
        if (!additions.isEmpty()) {
            notifyListeners(Change.ADDITION, additions);
        }
    }

    protected void addSplit(List<T> instances, T prototype, long quantity) {
        IIngredientMatcher<T, M> matcher = component.getMatcher();
        long maxQuantity = matcher.getMaximumQuantity();
        while (quantity > 0) {
            long chunk = Math.min(quantity, maxQuantity);
            instances.add(matcher.withQuantity(prototype, chunk));
            quantity -= chunk;
        }
    }

    protected void notifyListeners(Change change, Collection<T> instances) {
        for (IChangeListener<T, M> listener : listeners) {
            listener.onChange(change, instances);
        }
    }

}
