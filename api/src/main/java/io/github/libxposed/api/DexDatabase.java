package io.github.libxposed.api;

import android.database.Cursor;
import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.Closeable;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;

import io.github.libxposed.annotation.SinceApi;

/**
 * Read-only SQL over the dex files of a {@link ClassLoader}, opened by
 * {@link XposedInterface#openDex(ClassLoader)}.
 *
 * <p>Queries describe code that has not been loaded. Nothing here loads a class except
 * {@link #getExecutable} and {@link #getField}.</p>
 *
 * <h2>Cost and threads</h2>
 * <p>Nothing is read from the dex files until the first query runs. That query decodes the parts it
 * needs, which can take hundreds of milliseconds for a large app, and the caller's thread blocks for
 * all of it. Later queries reuse decoded data. Prefer a worker thread. When hooks must be installed
 * before the app's own code runs, put every query in one {@link Batch}: statements in a batch share
 * their scans.</p>
 * <p>All methods may be called from any thread. Calls on one database, its batches and its cursors
 * run one at a time, and {@link #close()} waits for them. A query may also wait for another module that
 * queries the same files. Like any {@link Cursor}, one cursor must not be moved by two threads. Only
 * {@link CancellationSignal#cancel()} takes effect during another call.</p>
 *
 * <h2>Lifetime</h2>
 * <p>The database keeps its class loader and decoded data alive until {@link #close()}. Decoded data
 * that no database uses any more is released a few seconds later. Close the database when the hooks are
 * installed. Closing it closes all of its batches and cursors.</p>
 *
 * <h2>Failures</h2>
 * <p>Invalid SQL fails the whole batch. If a statement fails while computing its rows, only
 * its cursor reports the error. Other statements keep their complete results. Statement numbers
 * in error messages start at zero.</p>
 * <p>Cancellation, unreadable input and lack of memory affect the whole batch. Closing the
 * batch or the database closes all its cursors.</p>
 * <p>If a row is too large for the cursor window, moving to it throws
 * {@link android.database.sqlite.SQLiteBlobTooBigException}. Move to another row before reading
 * values. Other cursors are unaffected.</p>
 */
@SinceApi(XposedInterface.API_104)
public interface DexDatabase extends Closeable {
    /**
     * Runs one statement. If it fails while computing rows, this call throws
     * {@link android.database.sqlite.SQLiteException} before returning a cursor.
     *
     * @param sql  A single read-only statement
     * @param args Values for parameters {@code ?1}, {@code ?2} and so on: {@link String} for TEXT,
     *             {@link Byte}, {@link Short}, {@link Integer} or {@link Long} for INTEGER,
     *             {@link Float} or {@link Double} for REAL, and {@code null} for {@code NULL}.
     *             Parameters without a value are {@code NULL}. Write a single {@code null} argument
     *             as {@code (Object) null}, because Java takes a bare {@code null} for the array
     * @return A cursor positioned before the first row. Close it when done.
     * @throws android.database.sqlite.SQLiteException If the statement cannot be run
     * @throws IllegalArgumentException                If an argument has another type
     * @throws IllegalStateException                   If this database is closed
     */
    @NonNull
    Cursor query(@NonNull String sql, @Nullable Object... args);

    /**
     * Starts an empty batch.
     *
     * @throws IllegalStateException If this database is closed
     */
    @NonNull
    Batch newBatch();

    /**
     * Resolves a value of {@code methods.descriptor}, such as
     * {@code Lcom/example/Player;->play(I)V}, in the class loader of this database. The declaring
     * class is loaded but not initialized. The return type takes part in the match, so a bridge
     * method and its target are distinct.
     *
     * @return The method, or the constructor for {@code <init>}, ready for
     * {@link XposedInterface#hook(Executable)}
     * @throws ClassNotFoundException If a class in the descriptor cannot be loaded
     * @throws NoSuchMethodException  If the class has no such member. {@code <clinit>} never has one,
     *                                use {@link XposedInterface#hookClassInitializer(Class)}
     */
    @NonNull
    Executable getExecutable(@NonNull String descriptor) throws ClassNotFoundException, NoSuchMethodException;

    /**
     * Resolves a value of {@code fields.descriptor}, such as {@code Lcom/example/Player;->volume:I},
     * in the class loader of this database. The declaring class is loaded but not initialized.
     *
     * @throws ClassNotFoundException If a class in the descriptor cannot be loaded
     * @throws NoSuchFieldException   If the class has no such field
     */
    @NonNull
    Field getField(@NonNull String descriptor) throws ClassNotFoundException, NoSuchFieldException;

    /**
     * Releases this database with all of its batches and cursors. Idempotent.
     */
    @Override
    void close();

    /**
     * Statements that are planned and run together.
     */
    @SinceApi(XposedInterface.API_104)
    interface Batch extends Closeable {
        /**
         * Adds a statement. Reading the cursor before {@link #execute} returns successfully
         * throws {@link IllegalStateException}.
         *
         * <p>If the statement fails while computing rows, every call to {@link Cursor#getCount()}
         * and every move throws {@link android.database.sqlite.SQLiteException}. The cursor
         * never returns partial results.</p>
         *
         * @param sql  A single read-only statement
         * @param args Values for parameters {@code ?1}, {@code ?2} and so on, of the types that
         *             {@link DexDatabase#query} takes. Parameters without a value are {@code NULL}
         * @return A cursor positioned before the first row. Closing it leaves other cursors open.
         * @throws IllegalArgumentException If an argument has another type
         * @throws IllegalStateException    If this batch was executed or closed
         */
        @NonNull
        Cursor query(@NonNull String sql, @Nullable Object... args);

        /**
         * Runs the batch once. If this call throws, no cursor in the batch is usable.
         * It can return successfully even if a statement failed while computing rows.
         * Read each cursor to check its result.
         *
         * @param signal Cancels this batch, including later reads of its cursors, from another thread.
         *               Use one signal for one batch. May be {@code null}
         * @throws android.database.sqlite.SQLiteException If a statement cannot be prepared or
         *                                                 bound, or the engine cannot run the batch
         * @throws android.os.OperationCanceledException   If {@code signal} was canceled
         * @throws IllegalStateException                   If this batch is empty, executed or closed
         */
        void execute(@Nullable CancellationSignal signal);

        /**
         * Releases the results of this batch and closes its cursors. Idempotent.
         */
        @Override
        void close();
    }
}
