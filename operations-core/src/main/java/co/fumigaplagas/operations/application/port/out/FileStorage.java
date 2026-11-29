package co.fumigaplagas.operations.application.port.out;

/** Archivos (fotos) fuera de la BD (RNF-05). Hoy disco local; MinIO/S3 cambiando solo el adaptador. */
public interface FileStorage {
    void store(String key, byte[] content);

    byte[] read(String key);
}
