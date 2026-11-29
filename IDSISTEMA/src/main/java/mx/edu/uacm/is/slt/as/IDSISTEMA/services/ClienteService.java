package mx.edu.uacm.is.slt.as.IDSISTEMA.services;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import mx.edu.uacm.is.slt.as.IDSISTEMA.Cliente;
import mx.edu.uacm.is.slt.as.IDSISTEMA.ClienteRepository;
import mx.uacm.polizas.client.SistemaDuenoClient;
import org.springframework.stereotype.Service;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Optional;

@Service
public class ClienteService {

    private final ClienteRepository clienteRepository;
    private final SistemaDuenoClient sistemaDuenoClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public ClienteService(ClienteRepository clienteRepository,
                          SistemaDuenoClient sistemaDuenoClient) {
        this.clienteRepository = clienteRepository;
        this.sistemaDuenoClient = sistemaDuenoClient;
    }

    private String formatearFecha(Date fechaNacimiento) {
        if (fechaNacimiento == null) {
            return "1970-01-01";
        }
        return new SimpleDateFormat("yyyy-MM-dd").format(fechaNacimiento);
    }

    private Date parsearFechaRemota(String textoFecha) {
        if (textoFecha == null || textoFecha.isBlank()) {
            return null;
        }
        try {
            String base = textoFecha.length() >= 10 ? textoFecha.substring(0, 10) : textoFecha;
            return new SimpleDateFormat("yyyy-MM-dd").parse(base);

        } catch (Exception ignored) {
            return null;
        }
    }

    public String registrarCliente(String curp, String nombres, String primerApellido,
                                   String segundoApellido, String direccion, Date fechaNacimiento) {
        try {
            if (curp == null || curp.isBlank() || nombres == null || nombres.isBlank()
                    || primerApellido == null || primerApellido.isBlank()) {
                return "[ERROR DE VALIDACIÓN]: CURP, nombres y primer apellido son obligatorios.";
            }

            String curpNormalizada = curp.trim().toUpperCase();
            if (clienteRepository.existsById(curpNormalizada)) {
                return "[EX-CYR]: El cliente con CURP " + curpNormalizada + " ya está registrado.";
            }

            String nombresLimpios = nombres.trim();
            String primerApellidoLimpio = primerApellido.trim();
            String segundoApellidoLimpio = segundoApellido != null ? segundoApellido.trim() : "";
            String direccionLimpia = direccion != null ? direccion.trim() : "";
            String fechaFormateada = formatearFecha(fechaNacimiento);

            String respuestaRemota = sistemaDuenoClient.registrarCliente(
                    curpNormalizada,
                    direccionLimpia,
                    fechaFormateada,
                    nombresLimpios,
                    primerApellidoLimpio,
                    segundoApellidoLimpio
            );
           // System.out.println("[DEBUG SistemaDueno registrarCliente]: " + respuestaRemota);

            Cliente nuevoCliente = new Cliente(
                    curpNormalizada,
                    nombresLimpios,
                    primerApellidoLimpio,
                    segundoApellidoLimpio,
                    direccionLimpia,
                    fechaNacimiento
            );
            clienteRepository.save(nuevoCliente);

            return "[ÉXITO]: Cliente " + nombresLimpios + " " + primerApellidoLimpio
                    + " registrado correctamente | Sistema Dueño: " + respuestaRemota;
        } catch (Exception ex) {
            return "[EX-DND]: No fue posible completar el registro del cliente (" + ex.getMessage() + ").";
        }
    }

    public String modificarCliente(String curp, String nuevaDireccion) {
        return modificarCliente(curp, null, null, null, nuevaDireccion, null);
    }

    public String modificarCliente(String curp, String nombres, String primerApellido,
                                   String segundoApellido, String nuevaDireccion, Date fechaNacimiento) {
        try {
            if (curp == null || curp.isBlank()) {
                return "[ERROR DE VALIDACIÓN]: Debe indicar la CURP del cliente.";
            }

            String curpNormalizada = curp.trim().toUpperCase();

            // 1. Consultar primero en el Sistema Dueño (GET /cliente/{curp})
            String jsonConsultado = null;
            try {
                jsonConsultado = sistemaDuenoClient.consultarCliente(curpNormalizada);
                //3System.out.println("[DEBUG SistemaDueno consultarCliente antes de modificar]: " + jsonConsultado);
            } catch (Exception ignored) {
            }

            final String clienteRemotoJson = jsonConsultado;

            Optional<Cliente> encontradoLocal = clienteRepository.findById(curpNormalizada);

            if (encontradoLocal.isEmpty() && (clienteRemotoJson == null || clienteRemotoJson.isBlank())) {
                return "[ALERTA]: No existe un cliente registrado con la CURP " + curpNormalizada
                        + " ni localmente ni en el Sistema Dueño.";
            }

            Cliente cliente = encontradoLocal.orElseGet(() -> reconstruirClienteDesdeJson(clienteRemotoJson, curpNormalizada));

            // Completar datos faltantes desde el JSON remoto si el cliente solo existía allá
            if (clienteRemotoJson != null && !clienteRemotoJson.isBlank()) {
                JsonNode nodoRemoto = objectMapper.readTree(clienteRemotoJson);
                if ((cliente.getNombres() == null || cliente.getNombres().isBlank()) && nodoRemoto.hasNonNull("nombres")) {
                    cliente.setNombres(nodoRemoto.get("nombres").asText().trim());
                }
                if ((cliente.getPrimerApellido() == null || cliente.getPrimerApellido().isBlank()) && nodoRemoto.hasNonNull("primerApellido")) {
                    cliente.setPrimerApellido(nodoRemoto.get("primerApellido").asText().trim());
                }
                if ((cliente.getSegundoApellido() == null || cliente.getSegundoApellido().isBlank()) && nodoRemoto.hasNonNull("segundoApellido")) {
                    String seg = nodoRemoto.get("segundoApellido").asText().trim();
                    cliente.setSegundoApellido("null".equalsIgnoreCase(seg) ? "" : seg);
                }
                if ((cliente.getDireccion() == null || cliente.getDireccion().isBlank()) && nodoRemoto.hasNonNull("direccion")) {
                    cliente.setDireccion(nodoRemoto.get("direccion").asText().trim());
                }
                if (cliente.getFechaNacimiento() == null && nodoRemoto.hasNonNull("fechaNacimiento")) {
                    cliente.setFechaNacimiento(parsearFechaRemota(nodoRemoto.get("fechaNacimiento").asText()));
                }
            }

            // 2. Aplicar los cambios solicitados
            if (nombres != null && !nombres.isBlank()) {
                cliente.setNombres(nombres.trim());
            }
            if (primerApellido != null && !primerApellido.isBlank()) {
                cliente.setPrimerApellido(primerApellido.trim());
            }
            if (segundoApellido != null) {
                cliente.setSegundoApellido(segundoApellido.trim());
            }
            if (nuevaDireccion != null && !nuevaDireccion.isBlank()) {
                cliente.setDireccion(nuevaDireccion.trim());
            }
            if (fechaNacimiento != null) {
                cliente.setFechaNacimiento(fechaNacimiento);
            }

            // 3. Enviar actualización al Sistema Dueño (PUT /cliente/...)
            String respuestaRemota = sistemaDuenoClient.modificarCliente(
                    cliente.getCurp(),
                    cliente.getDireccion(),
                    formatearFecha(cliente.getFechaNacimiento()),
                    cliente.getNombres(),
                    cliente.getPrimerApellido(),
                    cliente.getSegundoApellido()
            );
            //System.out.println("[DEBUG SistemaDueno modificarCliente]: " + respuestaRemota);

            // 4. Guardar en base local
            clienteRepository.save(cliente);

            return "[ÉXITO]: Datos del cliente " + curpNormalizada
                    + " actualizados correctamente | Sistema Dueño: " + respuestaRemota;
        } catch (Exception ex) {
            return "[EX-DND]: No fue posible modificar al cliente (" + ex.getMessage() + ").";
        }
    }

    private Cliente reconstruirClienteDesdeJson(String json, String curpFallback) {
        String nombres = "";
        String primerApellido = "";
        String segundoApellido = "";
        String direccion = "";
        Date fecha = null;

        try {
            if (json != null && !json.isBlank()) {
                JsonNode nodo = objectMapper.readTree(json);
                if (nodo.hasNonNull("nombres")) {
                    nombres = nodo.get("nombres").asText().trim();
                }
                if (nodo.hasNonNull("primerApellido")) {
                    primerApellido = nodo.get("primerApellido").asText().trim();
                }
                if (nodo.hasNonNull("segundoApellido")) {
                    String seg = nodo.get("segundoApellido").asText().trim();
                    segundoApellido = "null".equalsIgnoreCase(seg) ? "" : seg;
                }
                if (nodo.hasNonNull("direccion")) {
                    direccion = nodo.get("direccion").asText().trim();
                }
                if (nodo.hasNonNull("fechaNacimiento")) {
                    fecha = parsearFechaRemota(nodo.get("fechaNacimiento").asText());
                }
            }
        } catch (Exception ignored) {
        }

        return new Cliente(curpFallback, nombres, primerApellido, segundoApellido, direccion, fecha);
    }

    public Cliente consultarCliente(String curp) {
        if (curp == null || curp.isBlank()) {
            return null;
        }
        String curpNormalizada = curp.trim().toUpperCase();
        Optional<Cliente> local = clienteRepository.findById(curpNormalizada);
        if (local.isPresent()) {
            return local.get();
        }

        try {
            String remotoJson = sistemaDuenoClient.consultarCliente(curpNormalizada);
            if (remotoJson != null && !remotoJson.isBlank()) {
                Cliente reconstruido = reconstruirClienteDesdeJson(remotoJson, curpNormalizada);
                return clienteRepository.save(reconstruido);
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public List<Cliente> consultarClientes() {
        return clienteRepository.findAll();
    }
}