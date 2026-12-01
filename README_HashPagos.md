# Cadena de hashes SHA-256 en la tabla `Pago`

Implementación rudimentaria de "blockchain" sobre los pagos de TicketMaster Mobile.
Cada pago guarda el hash del pago anterior y su propio hash, de modo que si se altera
cualquier pago ya registrado, su hash deja de coincidir y la cadena se rompe.

No incluye consenso distribuido, minería ni P2P: solo cálculo de hashes, encadenamiento
y detección de alteraciones.

---

## 1. Cómo funciona

```
hash_actual = SHA-256( ID_Pago | FechaPago | ID_Orden | ID_MetodoPago | Monto |
                       EstadoPago | ReferenciaExterna | UltimosCuatroDigitos |
                       NombreTitular | CuentaPaypal | PrevHash )
```

- Los campos se concatenan con el separador `|`, en ese orden exacto.
- `Monto` se escribe siempre con 2 decimales y punto decimal (`315.00`), sin importar el idioma del teléfono.
- Los campos nulos se tratan como cadena vacía.
- El primer pago de la cadena usa como `PrevHash` el valor génesis: 64 ceros.

Ejemplo de cadena (datos reales de la base):

| ID_Pago | PrevHash | HashActual |
|---|---|---|
| 1 | `0000…0000` (génesis) | `ba92d24e…` |
| 2 | `ba92d24e…` (= HashActual del 1) | `baf886ac…` |
| 3 | `baf886ac…` (= HashActual del 2) | `90abcc4b…` |
| 4 | `90abcc4b…` (= HashActual del 3) | `2ee375cb…` |

---

## 2. Campos agregados a la tabla `Pago`

| Campo | Tipo | Nulo | Descripción |
|---|---|---|---|
| `PrevHash` | TEXT | Sí (en el esquema) | Hash del pago inmediatamente anterior. En el primer pago son 64 ceros. |
| `HashActual` | TEXT | Sí (en el esquema) | SHA-256 calculado con la fórmula de la sección 1. |

Quedan nullable en el esquema para que la migración sea simple (igual que la migración 3→4).
En la práctica, todo pago guardado por la app tiene ambos campos llenos.

---

## 3. Archivos modificados y funciones

### 3.1 `data/CadenaPagos.java` (archivo nuevo)

Concentra toda la lógica del hash. Es una clase de utilidades (métodos estáticos).

| Elemento | Qué hace |
|---|---|
| `GENESIS` | Constante con 64 ceros. Es el `PrevHash` del primer pago. |
| `sha256(String texto)` | Calcula el SHA-256 del texto (codificado en UTF-8) usando `java.security.MessageDigest` y lo devuelve como cadena hexadecimal de 64 caracteres. No requiere librerías externas. |
| `calcularHash(Pago p, String prevHash)` | Arma el texto con el formato fijo de la sección 1 a partir de los datos del pago y del `prevHash`, y devuelve su SHA-256. Es la única función que define qué campos entran al hash. |
| `nz(String s)` (privada) | Devuelve `""` si el valor es nulo, para que los campos opcionales produzcan siempre el mismo texto. |
| `insertarYSellar(AppDatabase db, Pago pago)` | Sustituye a `pagoDao().insertar(pago)`. Dentro de una transacción: (1) inserta el pago para obtener su ID autogenerado, (2) consulta el hash del pago anterior (o usa `GENESIS` si no hay), (3) calcula el hash del pago y (4) guarda `PrevHash` y `HashActual`. Al ser una sola transacción, si algo falla no queda un pago sin sellar y dos pagos simultáneos no pueden tomar el mismo `PrevHash`. |
| `Resultado` (clase interna) | Objeto con el resultado de la verificación: `valida` (boolean), `idPagoRoto` (ID del pago con problema, o -1), `motivo` (texto) y `total` (pagos revisados). |
| `verificar(AppDatabase db)` | Recorre todos los pagos en orden de ID. Para cada uno comprueba (a) que su `PrevHash` sea igual al `HashActual` del anterior y (b) que recalcular su hash dé el mismo valor guardado. Se detiene en el primer problema y lo reporta. Debe llamarse desde un hilo de fondo. |

> **Estado actual:** `verificar()` ya existe y funciona, pero todavía no está conectada a ninguna pantalla ni botón.

### 3.2 `data/entity/Pago.java`

| Cambio | Qué hace |
|---|---|
| `prevHash` (`@ColumnInfo(name = "PrevHash")`) | Mapea la columna `PrevHash`. |
| `hashActual` (`@ColumnInfo(name = "HashActual")`) | Mapea la columna `HashActual`. |

### 3.3 `data/dao/PagoDao.java`

| Consulta agregada | Qué hace |
|---|---|
| `hashAnteriorA(int idPago)` | Devuelve el `HashActual` del pago con el ID más alto que sea menor a `idPago`. Devuelve `null` si no existe (es el primer pago). |
| `sellar(int idPago, String prev, String hash)` | Actualiza `PrevHash` y `HashActual` de un pago. Es la única operación de actualización sobre `Pago` y solo se usa desde `insertarYSellar`. |
| `listarEnOrden()` | Devuelve todos los pagos ordenados por `ID_Pago` ascendente. La usa `verificar()`. |

### 3.4 `data/AppDatabase.java`

| Cambio | Qué hace |
|---|---|
| `version = 5` | Sube la versión de la base de datos de 4 a 5. |
| `MIGRATION_4_5` | Migración que (1) agrega las columnas `PrevHash` y `HashActual` con `ALTER TABLE`, (2) lee los pagos que ya existían en orden de ID y (3) calcula y guarda sus hashes encadenados empezando por `GENESIS`. Así los pagos anteriores a este cambio también quedan dentro de la cadena. |
| `.addMigrations(..., MIGRATION_4_5)` | Registra la nueva migración en el `Room.databaseBuilder`. |

Al compilar, Room genera automáticamente `app/schemas/.../5.json`.

### 3.5 `data/repository/CompraRepository.java`

| Cambio | Qué hace |
|---|---|
| `ejecutarCompra`, paso 7 | Reemplaza `db.pagoDao().insertar(pago)` por `CadenaPagos.insertarYSellar(db, pago)`, de modo que cada compra nueva queda sellada en la cadena. Ya estaba dentro de `db.runInTransaction`. |

### 3.6 `data/remote/OrdenesFirestore.java`

| Cambio | Qué hace |
|---|---|
| `importar`, al insertar el pago | Reemplaza `db.pagoDao().insertar(pago)` por `CadenaPagos.insertarYSellar(db, pago)`, de modo que los pagos restaurados desde Firestore también se encadenan. |

---

## 4. Flujo completo al registrar un pago

```
Compra  →  CompraRepository.ejecutarCompra
              └─ CadenaPagos.insertarYSellar
                    ├─ INSERT del pago (se genera el ID)
                    ├─ PagoDao.hashAnteriorA(id)  →  prev (o GENESIS)
                    ├─ CadenaPagos.calcularHash(pago, prev)
                    └─ PagoDao.sellar(id, prev, hash)
```

---

## 5. Cómo comprobar que funciona

1. Haz dos o tres compras en la app.
2. Abre **App Inspection → Database Inspector** en Android Studio y revisa la tabla `Pago`.
3. Verifica que:
   - todos los pagos tengan `PrevHash` y `HashActual` de 64 caracteres;
   - el primer pago tenga `PrevHash` con puros ceros;
   - el `PrevHash` de cada pago sea igual al `HashActual` del anterior.

### Prueba de alteración (manual)

Modifica un dato de un pago ya registrado, por ejemplo desde Database Inspector:

```sql
UPDATE Pago SET Monto = 1.00 WHERE ID_Pago = 2;
```

Al recalcular el hash del pago 2 con sus datos actuales, el resultado ya no coincide con
su `HashActual` guardado, y `CadenaPagos.verificar(db)` reportará
"Los datos del pago fueron alterados" indicando el pago 2.

---

## 6. Reglas importantes para no romper la cadena

- **No cambies el formato de `calcularHash`** (orden de campos, separador, decimales, tratamiento de nulos). Cualquier cambio hace que todos los hashes ya guardados dejen de coincidir.
- **No agregues campos nuevos a `Pago` sin decidir si entran al hash.** Si entran, hay que recalcular toda la cadena con una migración.
- **Inserta siempre con `CadenaPagos.insertarYSellar`**, nunca con `pagoDao().insertar` directo, o ese pago quedará sin hash y la cadena fallará.

---

## 7. Limitaciones

- **Borrar el último pago no se detecta**, porque no hay un pago siguiente cuyo `PrevHash` lo delate. Borrar uno intermedio sí se detecta.
- **La cadena es local a cada dispositivo.** Los pagos importados de Firestore se encadenan en el momento de la importación, según su orden de inserción (`ID_Pago`), no según su fecha.
- **No hay llave secreta.** Quien tenga acceso al archivo `.db` podría alterar un pago y recalcular toda la cadena posterior. El hash detecta alteraciones accidentales o descuidadas, no a un atacante con control total de la base.
- **El borrado en cascada** (`ON DELETE CASCADE` desde `Orden`) elimina el pago si se borra su orden, lo que rompe la cadena en el pago siguiente.
- **SHA-256 es un hash, no cifrado:** no se puede revertir y no oculta los datos; solo permite comprobar su integridad.

## 8. Posibles mejoras

- Usar **HMAC-SHA256** con una llave guardada en Android Keystore, para que no se pueda recalcular la cadena sin esa llave.
- Modelar los cambios de estado de un pago como **registros nuevos** en lugar de editarlos, más fiel a la idea de blockchain.
- Conectar `verificar()` a una pantalla que muestre los pagos con sus hashes y un botón "Verificar cadena", más un botón de debug para simular la alteración.
- Guardar el hash del último pago en un lugar externo (por ejemplo Firestore) para poder detectar también el borrado del último registro.
