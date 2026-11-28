package co.lacava.gestion.inventory.application;

import java.util.List;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import co.lacava.gestion.inventory.domain.OutputType;
import co.lacava.gestion.inventory.infrastructure.OutputTypeRepository;
import co.lacava.gestion.inventory.infrastructure.StockMovementRepository;
import co.lacava.gestion.shared.error.BusinessException;

/** Tipos de salida de inventario (LCV-HU-25, D53, D58): los administra solo el administrador. */
@Service
public class OutputTypeService {

    public static final String DUPLICATE_NAME = "Ya existe un tipo de salida con ese nombre.";
    public static final String NOT_FOUND = "El tipo de salida no existe.";
    public static final String HAS_MOVEMENTS =
            "No se puede eliminar el tipo de salida porque tiene movimientos. Desactívalo para que no se pueda elegir.";

    private final OutputTypeRepository outputTypes;
    private final StockMovementRepository movements;

    public OutputTypeService(OutputTypeRepository outputTypes, StockMovementRepository movements) {
        this.outputTypes = outputTypes;
        this.movements = movements;
    }

    /** Todos por nombre, o solo los activos (lo que lista "Registrar salida"). */
    @Transactional(readOnly = true)
    public List<OutputTypeView> list(boolean onlyActive) {
        List<OutputType> found = onlyActive ? outputTypes.findByActiveTrueOrderByNameAsc()
                : outputTypes.findAllByOrderByNameAsc();
        return found.stream().map(OutputTypeService::view).toList();
    }

    @Transactional
    public OutputTypeView create(String name) {
        String trimmed = name.trim();
        if (outputTypes.existsByNameIgnoreCase(trimmed)) {
            throw BusinessException.conflict(DUPLICATE_NAME);
        }
        try {
            return view(outputTypes.saveAndFlush(new OutputType(trimmed)));
        } catch (DataIntegrityViolationException e) {
            throw BusinessException.conflict(DUPLICATE_NAME);
        }
    }

    @Transactional
    public OutputTypeView rename(long id, String name) {
        OutputType type = find(id);
        String trimmed = name.trim();
        if (outputTypes.existsByNameIgnoreCaseAndIdNot(trimmed, id)) {
            throw BusinessException.conflict(DUPLICATE_NAME);
        }
        type.rename(trimmed);
        try {
            outputTypes.flush();
        } catch (DataIntegrityViolationException e) {
            throw BusinessException.conflict(DUPLICATE_NAME);
        }
        return view(type);
    }

    @Transactional
    public OutputTypeView setActive(long id, boolean active) {
        OutputType type = find(id);
        type.setActive(active);
        return view(type);
    }

    /** Elimina un tipo sin movimientos; con movimientos: 409 (solo se desactiva). */
    @Transactional
    public void delete(long id) {
        OutputType type = find(id);
        if (movements.existsByOutputTypeId(id)) {
            throw BusinessException.conflict(HAS_MOVEMENTS);
        }
        try {
            outputTypes.delete(type);
            outputTypes.flush();
        } catch (DataIntegrityViolationException e) {
            throw BusinessException.conflict(HAS_MOVEMENTS);
        }
    }

    private OutputType find(long id) {
        return outputTypes.findById(id).orElseThrow(() -> BusinessException.notFound(NOT_FOUND));
    }

    private static OutputTypeView view(OutputType type) {
        return new OutputTypeView(type.getId(), type.getName(), type.isActive());
    }

    public record OutputTypeView(Long id, String name, boolean active) {
    }
}
