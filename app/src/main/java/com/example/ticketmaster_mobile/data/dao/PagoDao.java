package com.example.ticketmaster_mobile.data.dao;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Upsert;
import java.util.List;

import com.example.ticketmaster_mobile.data.entity.Pago;

@Dao
public interface PagoDao {

    @Insert
    long insertar(Pago pago);

    @Query("SELECT * FROM Pago WHERE ID_Orden = :idOrden LIMIT 1")
    Pago buscarPorOrden(int idOrden);

    @Query("SELECT COUNT(*) FROM Pago WHERE ReferenciaExterna = :referencia")
    int contarPorReferencia(String referencia);

    // --- Cadena de hashes ---
    @Query("SELECT HashActual FROM Pago WHERE ID_Pago < :idPago ORDER BY ID_Pago DESC LIMIT 1")
    String hashAnteriorA(int idPago);

    @Query("UPDATE Pago SET PrevHash = :prev, HashActual = :hash WHERE ID_Pago = :idPago")
    void sellar(int idPago, String prev, String hash);

    @Query("SELECT * FROM Pago ORDER BY ID_Pago ASC")
    List<Pago> listarEnOrden();
}
