package co.fumigaplagas.operations.adapter.out.storage;

import co.fumigaplagas.operations.application.port.out.FileStorage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Archivos en disco local (RNF-05: fuera de la BD).
 * shortcut: un solo servidor; con varias instancias o en la nube, cambiar por un adaptador MinIO/S3 (el puerto no cambia).
 */
public class LocalFileStorage implements FileStorage {
    private final Path root;

    public LocalFileStorage(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    @Override
    public void store(String key, byte[] content) {
        Path target = resolve(key);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, content);
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo guardar " + key, e);
        }
    }

    @Override
    public byte[] read(String key) {
        try {
            return Files.readAllBytes(resolve(key));
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo leer " + key, e);
        }
    }

    /** Evita salir de la carpeta raiz con claves tipo "../../etc/passwd". */
    private Path resolve(String key) {
        Path p = root.resolve(key).normalize();
        if (!p.startsWith(root)) throw new IllegalArgumentException("Clave de archivo invalida");
        return p;
    }
}
