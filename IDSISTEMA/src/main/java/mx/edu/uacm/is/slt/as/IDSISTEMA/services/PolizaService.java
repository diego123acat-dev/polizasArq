package mx.edu.uacm.is.slt.as.IDSISTEMA.services;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import mx.edu.uacm.is.slt.as.IDSISTEMA.ClienteRepository;
import mx.edu.uacm.is.slt.as.IDSISTEMA.Poliza;
import mx.edu.uacm.is.slt.as.IDSISTEMA.PolizaRepository;
import mx.uacm.polizas.client.SistemaDuenoClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
public class PolizaService {

    private final SistemaDuenoClient sistemaDuenoClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired(required = false)
    private PolizaRepository polizaRepository;

    @Autowired(required = false)
    private ClienteRepository clienteRepository;

    public PolizaService(SistemaDuenoClient sistemaDuenoClient) {
        this.sistemaDuenoClient = sistemaDuenoClient;
    }

    public String consultarPoliza(String clave) {
        try {
            if (clave == null || clave.isBlank()) {
                return "[ERROR DE VALIDACIÓN]: Debe ingresar la clave de la póliza.";
            }
            return sistemaDuenoClient.consultarPoliza(clave.trim());
        } catch (Exception ex) {
            ex.printStackTrace();
            return "[EX-DND]: El Sistema Dueño no está disponible para consultar la póliza (" + ex.getMessage() + ").";
        }
    }

    public String consultarPolizasPorCliente(String curpCliente) {
        try {
            if (curpCliente == null || curpCliente.isBlank()) {
                return "[ERROR DE VALIDACIÓN]: Debe ingresar la CURP del cliente.";
            }
            return sistemaDuenoClient.consultarPolizasPorCliente(curpCliente.trim().toUpperCase());
        } catch (Exception ex) {
            ex.printStackTrace();
            return "[EX-DND]: El Sistema Dueño no está disponible para consultar pólizas del cliente (" + ex.getMessage() + ").";
        }
    }

    public String registrarPoliza(String clave, int tipo, double monto,
                                  String descripcion, String curpCliente) {
        try {
            if (clave == null || clave.isBlank() || curpCliente == null || curpCliente.isBlank()) {
                return "[ERROR DE VALIDACIÓN]: La clave de póliza y la CURP del cliente son obligatorias.";
            }
            if (monto <= 0) {
                return "[ERROR DE VALIDACIÓN]: El monto asegurado debe ser mayor a 0.";
            }

            String curpNormalizada = curpCliente.trim().toUpperCase();
            if (clienteRepository != null && !clienteRepository.existsById(curpNormalizada)) {
                return "[EX-CNR]: El cliente con CURP " + curpNormalizada + " no está registrado.";
            }

            String claveNormalizada = clave.trim();
            if (polizaRepository != null && polizaRepository.existsById(claveNormalizada)) {
                return "[EX-PYR]: La póliza con clave " + claveNormalizada + " ya está registrada.";
            }

            String descripcionLimpia = descripcion != null ? descripcion.trim() : "";
            String respuestaRemota = sistemaDuenoClient.registrarPoliza(
                    claveNormalizada, tipo, monto, descripcionLimpia, curpNormalizada);
           // System.out.println("[DEBUG SistemaDueno registrarPoliza]: " + respuestaRemota);

            if (polizaRepository != null) {
                Poliza poliza = new Poliza(claveNormalizada, tipo, monto, descripcionLimpia);
                polizaRepository.save(poliza);
            }

            return "[ÉXITO]: Póliza " + claveNormalizada + " registrada para el cliente " + curpNormalizada
                    + (respuestaRemota != null && !respuestaRemota.isBlank()
                    ? " | Sistema Dueño: " + respuestaRemota
                    : ".");
        } catch (Exception ex) {
            ex.printStackTrace();
            return "[EX-DND]: No fue posible registrar la póliza en el Sistema Dueño (" + ex.getMessage() + ").";
        }
    }

    public String modificarPoliza(String clave, double monto, String descripcion) {
        return modificarPoliza(clave, null, monto, descripcion, "");
    }

    public String modificarPoliza(String clave, Integer tipo, double monto, String descripcion) {
        return modificarPoliza(clave, tipo, monto, descripcion, "");
    }

    public String modificarPoliza(String clave, Integer tipo, double monto,
                                  String descripcion, String curpCliente) {
        try {
            if (clave == null || clave.isBlank()) {
                return "[ERROR DE VALIDACIÓN]: La clave de la póliza es obligatoria (y no puede modificarse).";
            }
            if (monto <= 0) {
                return "[ERROR DE VALIDACIÓN]: El monto asegurado debe ser mayor a 0.";
            }

            String claveNormalizada = clave.trim();

            // 1. Consultar primero en el Sistema Dueño
            String polizaRemotaJson = sistemaDuenoClient.consultarPoliza(claveNormalizada);
            //System.out.println("[DEBUG SistemaDueno consultarPoliza antes de modificar]: " + polizaRemotaJson);

            if (polizaRemotaJson == null || polizaRemotaJson.isBlank()) {
                return "[ALERTA]: No se encontró la póliza con clave " + claveNormalizada + " en el Sistema Dueño.";
            }

            JsonNode nodoRemoto = objectMapper.readTree(polizaRemotaJson);
            int tipoRemoto = nodoRemoto.has("tipo") ? nodoRemoto.get("tipo").asInt() : 0;
            String descripcionRemota = nodoRemoto.hasNonNull("descripcion")
                    ? nodoRemoto.get("descripcion").asText().trim()
                    : "";
            String curpRemota = nodoRemoto.hasNonNull("curpCliente")
                    ? nodoRemoto.get("curpCliente").asText().trim().toUpperCase()
                    : "";

            // 2. Buscar en local o inicializar con los datos traídos del Sistema Dueño
            Optional<Poliza> encontradaLocal = (polizaRepository != null)
                    ? polizaRepository.findById(claveNormalizada)
                    : Optional.empty();

            Poliza poliza = encontradaLocal.orElseGet(() ->
                    new Poliza(claveNormalizada, tipoRemoto, monto, descripcionRemota));

            int tipoFinal = (tipo != null) ? tipo : tipoRemoto;
            String descripcionFinal = (descripcion != null && !descripcion.isBlank())
                    ? descripcion.trim()
                    : (!descripcionRemota.isBlank() ? descripcionRemota : poliza.getDescripcion());
            String curpFinal = (curpCliente != null && !curpCliente.isBlank())
                    ? curpCliente.trim().toUpperCase()
                    : curpRemota;

            // 3. Enviar modificación al Sistema Dueño (PUT /poliza/...)
            String respuestaRemota = sistemaDuenoClient.modificarPoliza(
                    claveNormalizada, tipoFinal, monto, descripcionFinal, curpFinal);
           // System.out.println("[DEBUG SistemaDueno modificarPoliza]: " + respuestaRemota);

            // 4. Guardar o actualizar en base local
            if (polizaRepository != null) {
                poliza.setTipo(tipoFinal);
                poliza.setMonto(monto);
                poliza.setDescripcion(descripcionFinal);
                polizaRepository.save(poliza);
            }

            return "[ÉXITO]: Póliza " + claveNormalizada + " modificada correctamente."
                    + (respuestaRemota != null && !respuestaRemota.isBlank()
                    ? " | Sistema Dueño: " + respuestaRemota
                    : "");
        } catch (Exception ex) {
            ex.printStackTrace();
            return "[EX-DND]: No fue posible modificar la póliza (" + ex.getMessage() + ").";
        }
    }

    public String darDeBajaPoliza(String clave) {
        try {
            if (clave == null || clave.isBlank()) {
                return "[ERROR DE VALIDACIÓN]: Debe indicar la clave de la póliza a dar de baja.";
            }

            String claveNormalizada = clave.trim();

            // 1. Consultar primero en el Sistema Dueño
            String polizaRemotaJson = sistemaDuenoClient.consultarPoliza(claveNormalizada);
           // System.out.println("[DEBUG SistemaDueno consultarPoliza antes de baja]: " + polizaRemotaJson);

            if (polizaRemotaJson == null || polizaRemotaJson.isBlank()) {
                return "[ALERTA]: No se encontró la póliza con clave " + claveNormalizada + " en el Sistema Dueño.";
            }

            // 2. Dar de baja en el Sistema Dueño
            String respuestaRemota = sistemaDuenoClient.darDeBajaPoliza(claveNormalizada);
           // System.out.println("[DEBUG SistemaDueno darDeBajaPoliza]: " + respuestaRemota);

            // 3. Eliminar localmente si existía
            if (polizaRepository != null && polizaRepository.existsById(claveNormalizada)) {
                polizaRepository.deleteById(claveNormalizada);
            }

            return "[ÉXITO]: Póliza " + claveNormalizada + " dada de baja correctamente."
                    + (respuestaRemota != null && !respuestaRemota.isBlank()
                    ? " | Sistema Dueño: " + respuestaRemota
                    : "");
        } catch (Exception ex) {
            ex.printStackTrace();
            return "[EX-DND]: No fue posible dar de baja la póliza (" + ex.getMessage() + ").";
        }
    }
}