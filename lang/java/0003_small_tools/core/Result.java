import java.util.function.Function;
import java.util.NoSuchElementException;

/**
 * 2 status class
 * 
 *
 */
public abstract class Result<T, E> {

    // block other child class
    private Result(){}

    public abstract boolean isOk();

    public boolean isErr() {
        return !isOk();
    }

    public T ok() {
        throw new NoSuchElementException("no ok");
    }

    public E err() {
        throw new NoSuchElementException("no err");
    }

    public <S> Result<S, E> map(Function<T, S> conv) {
        if (isErr()) {
            return err(err());
        }
        return ok(conv.apply(ok()));
    }

    public <S, Q> Result<S, Q> mapOr(Function<T, S> conv, Function<E, Q> errorHandler) {
        if (isOk()) {
            return ok(conv.apply(ok()));
        } else {
            return err(errorHandler.apply(err()));
        }
    }

    public <S, Q> Result<S, Q> flatMap(Function<T, Result<S, Q>> conv) {
        return conv.apply(ok());
    }


    public static <T, E> Result<T, E> ok(T obj) {
        return new Ok<T, E>(obj);
    }

    public static <T, E> Result<T, E> err(E err) {
        return new Err<T, E>(err);
    }

    private static class Ok<T, E> extends Result<T, E> {
        private final T obj;
        public Ok(T obj) {
            this.obj = obj;
        }

        public T ok() {
            return obj;
        }

        @Override
        public boolean isOk() {
            return true;
        }
    }

    private static class Err<T, E> extends Result<T, E> {
        private final E errObj;
        public Err(E err) {
            this.errObj = err;
        }

        public E err() {
            return errObj;
        }

        @Override
        public boolean isOk() {
            return false;
        }
    }
}
