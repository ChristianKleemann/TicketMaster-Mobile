package com.example.ticketmaster_mobile.data;

import com.example.ticketmaster_mobile.data.entity.Pago;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Locale;

/**
 * Cadena de hashes SHA-256 sobre la tabla Pago (blockchain rudimentaria).
 * hash_actual = SHA-256(ID | fecha | datos del pago | prev_hash)
 * Cada pago guarda el hash del anterior; si se altera cualquier pago pasado, su hash recalculado
 * deja de coincidir y la cadena se rompe a partir de ahí.
 */
public final class CadenaPagos {

    /** prev_hash del primer pago de la cadena (64 ceros). */
    public static final String GENESIS =
            "0000000000000000000000000000000000000000000000000000000000000000";

    private CadenaPagos() {
    }

    public static String sha256(String texto) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256")
                    .digest(texto.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(64);
            for (byte b : h) sb.append(String.format(Locale.ROOT, "%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 no disponible", e);
        }
    }

    /**
     * Formato fijo y determinista: mismo orden de campos, separador '|', monto con 2 decimales y
     * Locale.ROOT (sin comas), y nulos como cadena vacía. Cualquier cambio aquí invalida los
     * hashes ya guardados. (Se usa StringBuilder y no String.join porque minSdk = 24.)
     */
    public static String calcularHash(Pago p, String prevHash) {
        StringBuilder sb = new StringBuilder();
        sb.append(p.idPago).append('|')
          .append(p.fechaPago).append('|')
          .append(p.idOrden).append('|')
          .append(p.idMetodoPago).append('|')
          .append(String.format(Locale.ROOT, "%.2f", p.monto)).append('|')
          .append(p.estadoPago).append('|')
          .append(nz(p.referenciaExterna)).append('|')
          .append(nz(p.ultimosCuatroDigitos)).append('|')
          .append(nz(p.nombreTitular)).append('|')
          .append(nz(p.cuentaPaypal)).append('|')
          .append(prevHash);
        return sha256(sb.toString());
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    /**
     * Sustituye a db.pagoDao().insertar(pago). Inserta el pago (el ID es autogenerado, por eso el
     * hash se calcula después) y lo sella con el hash del pago anterior, todo en una transacción.
     */
    public static void insertarYSellar(AppDatabase db, Pago pago) {
        db.runInTransaction(() -> {
            pago.idPago = (int) db.pagoDao().insertar(pago);
            String prev = db.pagoDao().hashAnteriorA(pago.idPago);
            if (prev == null) prev = GENESIS;
            pago.prevHash = prev;
            pago.hashActual = calcularHash(pago, prev);
            db.pagoDao().sellar(pago.idPago, pago.prevHash, pago.hashActual);
        });
    }

    public static class Resultado {
        public final boolean valida;
        /** ID del pago donde se detectó el problema, o -1 si la cadena es válida. */
        public final int idPagoRoto;
        public final String motivo;
        public final int total;

        Resultado(boolean valida, int idPagoRoto, String motivo, int total) {
            this.valida = valida;
            this.idPagoRoto = idPagoRoto;
            this.motivo = motivo;
            this.total = total;
        }
    }

    /** Recorre toda la cadena y reporta si es válida. Llamar desde un hilo de fondo. */
    public static Resultado verificar(AppDatabase db) {
        List<Pago> pagos = db.pagoDao().listarEnOrden();
        String esperado = GENESIS;
        for (Pago p : pagos) {
            if (!esperado.equals(p.prevHash)) {
                return new Resultado(false, p.idPago,
                        "PrevHash no coincide con el hash del pago anterior", pagos.size());
            }
            if (!calcularHash(p, p.prevHash).equals(p.hashActual)) {
                return new Resultado(false, p.idPago,
                        "Los datos del pago fueron alterados", pagos.size());
            }
            esperado = p.hashActual;
        }
        return new Resultado(true, -1, "Cadena íntegra", pagos.size());
    }
}
