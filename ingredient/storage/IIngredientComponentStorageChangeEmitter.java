package org.cyclops.commoncapabilities.api.ingredient.storage;

import org.cyclops.cyclopscore.ingredient.collection.IIngredientCollection;

/**
 * An optional companion of {@link IIngredientComponentStorage} that pushes changes in its contents to listeners,
 * so that consumers do not have to poll the storage to detect changes.
 *
 * A storage that implements this interface MUST adhere to the following contract:
 * <ul>
 *     <li>Every successful non-simulated insertion or extraction emits the actually moved instances
 *     as an {@link Change#ADDITION} or {@link Change#DELETION}.</li>
 *     <li>Simulated operations, and operations that move nothing, emit nothing.</li>
 *     <li>Changes that do not go through insertion or extraction, such as a reset or a full replacement
 *     of the contents, emit a {@link Change#DELETION} of all previous contents
 *     followed by an {@link Change#ADDITION} of all new contents.
 *     These two may be coalesced into the net difference.</li>
 *     <li>Applying all emitted changes in order to the contents at the time a listener was added
 *     yields the current contents of the storage.</li>
 * </ul>
 *
 * Adding a listener does not emit the current contents.
 * Listeners that need them should iterate over the storage after adding themselves.
 *
 * Listeners are invoked synchronously on the thread that performs the mutation, which is normally the server thread.
 * Listeners must not block, must not throw, and must not mutate the emitting storage.
 *
 * {@link DefaultIngredientComponentStorageChangeEmitter} can be used as a delegate to implement this interface.
 *
 * @param <T> The instance type.
 * @param <M> The matching condition parameter, may be Void.
 * @author rubensworks
 */
public interface IIngredientComponentStorageChangeEmitter<T, M> {

    /**
     * Add a listener. Adding a listener that is already present has no effect.
     * @param listener A change listener.
     */
    public void addChangeListener(IChangeListener<T, M> listener);

    /**
     * Remove a listener. Removing a listener that is not present has no effect.
     * @param listener A change listener.
     */
    public void removeChangeListener(IChangeListener<T, M> listener);

    public static enum Change {
        ADDITION,
        DELETION
    }

    @FunctionalInterface
    public static interface IChangeListener<T, M> {

        /**
         * Called when the contents of a storage have changed.
         *
         * Each instance carries the changed quantity, not the resulting quantity in the storage.
         * The collection is never empty, and may contain multiple instances that are equal when ignoring quantity,
         * for example when a quantity exceeds {@link org.cyclops.commoncapabilities.api.ingredient.IIngredientMatcher#getMaximumQuantity()}.
         * Consumers must therefore sum quantities per instance.
         *
         * The collection and its instances are not modified after this call,
         * so they may be retained, but they must not be modified.
         *
         * @param change The type of change.
         * @param instances The changed instances.
         */
        public void onChange(Change change, IIngredientCollection<T, M> instances);

    }

}
