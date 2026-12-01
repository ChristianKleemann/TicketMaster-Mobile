package com.example.ticketmaster_mobile;

import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.example.ticketmaster_mobile.data.AppDatabase;
import com.example.ticketmaster_mobile.data.CadenaPagos;
import com.example.ticketmaster_mobile.data.DatabaseExecutor;
import com.example.ticketmaster_mobile.data.entity.Pago;

import java.util.List;
import java.util.Locale;

/**
 * Pantalla de verificación de la cadena de hashes de los pagos. Al abrirse (y cada vez que se
 * pulsa el botón) recorre todos los pagos con {@link CadenaPagos#verificar} y muestra si la
 * cadena es íntegra o en qué pago se detectó una alteración, junto con la lista de pagos y sus
 * hashes abreviados.
 */
public class VerificacionCadenaActivity extends AppCompatActivity {

    /** Resultado de la verificación y los pagos leídos, para pintarlos juntos en el hilo principal. */
    private static class Salida {
        CadenaPagos.Resultado resultado;
        List<Pago> pagos;
    }

    private TextView tvEstado, tvDetalle, tvRegistros;
    private Button btnVerificar;
    private AppDatabase db;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_verificacion_cadena);

        tvEstado = findViewById(R.id.tvVerifEstado);
        tvDetalle = findViewById(R.id.tvVerifDetalle);
        tvRegistros = findViewById(R.id.tvVerifRegistros);
        btnVerificar = findViewById(R.id.btnVerificarCadena);

        db = AppDatabase.getInstance(this);
        btnVerificar.setOnClickListener(v -> verificar());

        verificar();
    }

    private void verificar() {
        btnVerificar.setEnabled(false);
        tvEstado.setText(R.string.verif_verificando);
        tvEstado.setTextColor(ContextCompat.getColor(this, R.color.tm_text_secondary));
        tvDetalle.setText("");

        DatabaseExecutor.runAsync(() -> {
            Salida salida = new Salida();
            salida.resultado = CadenaPagos.verificar(db);
            salida.pagos = db.pagoDao().listarEnOrden();
            return salida;
        }, salida -> {
            if (isFinishing() || isDestroyed()) return;
            pintar(salida);
            btnVerificar.setEnabled(true);
        });
    }

    private void pintar(Salida salida) {
        CadenaPagos.Resultado r = salida.resultado;

        if (r.total == 0) {
            tvEstado.setText(R.string.verif_sin_pagos);
            tvEstado.setTextColor(ContextCompat.getColor(this, R.color.tm_text_secondary));
            tvDetalle.setText(R.string.verif_sin_pagos_detalle);
        } else if (r.valida) {
            tvEstado.setText(R.string.verif_ok);
            tvEstado.setTextColor(ContextCompat.getColor(this, R.color.tm_success));
            tvDetalle.setText(getString(R.string.verif_ok_detalle, r.total));
        } else {
            tvEstado.setText(R.string.verif_roto);
            tvEstado.setTextColor(ContextCompat.getColor(this, R.color.tm_error));
            tvDetalle.setText(getString(R.string.verif_roto_detalle, r.idPagoRoto, r.motivo));
        }

        tvRegistros.setText(armarListaDePagos(salida));
    }

    /** Una entrada por pago: ID, monto y hashes abreviados. Marca con "!!" el pago donde se rompió. */
    private String armarListaDePagos(Salida salida) {
        if (salida.pagos.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (Pago p : salida.pagos) {
            boolean roto = !salida.resultado.valida && p.idPago == salida.resultado.idPagoRoto;
            sb.append(roto ? "!! " : "")
              .append(String.format(Locale.getDefault(), "Pago #%d  $%.2f", p.idPago, p.monto)).append('\n')
              .append("   prev: ").append(abreviar(p.prevHash)).append('\n')
              .append("   hash: ").append(abreviar(p.hashActual)).append("\n\n");
        }
        return sb.toString().trim();
    }

    private static String abreviar(String hash) {
        if (hash == null || hash.isEmpty()) return "(vacío)";
        return hash.length() > 12 ? hash.substring(0, 12) + "…" : hash;
    }
}
