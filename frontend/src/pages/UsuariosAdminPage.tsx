import { useState, useEffect } from 'react';
import { Container, Spinner, Alert, Button, Form } from 'react-bootstrap';
import { getTodosUsuarios, toggleEstadoUsuario } from '../api/usuariosApi';
import type { UsuarioResponse } from '../api/usuariosApi';
import EstadoBadge from '../components/ui/EstadoBadge';
import PageSpinner from '../components/ui/PageSpinner';
import SortableTh from '../components/ui/SortableTh';
import TableMessage from '../components/ui/TableMessage';
import { useSort } from '../components/ui/useSort';
import { showAlert } from '../store/dialogStore';
import { mensajeDeError } from '../utils/errores';

export default function UsuariosAdminPage() {
  const [usuarios, setUsuarios] = useState<UsuarioResponse[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [togglingId, setTogglingId] = useState<number | null>(null);

  const [searchTerm, setSearchTerm] = useState('');
  const [roleFilter, setRoleFilter] = useState('');

  useEffect(() => {
    const fetchUsuarios = async () => {
      try {
        setLoading(true);
        setError(null);
        const data = await getTodosUsuarios();
        setUsuarios(data);
      } catch (err) {
        setError(mensajeDeError(err, 'Error al cargar usuarios'));
      } finally {
        setLoading(false);
      }
    };

    fetchUsuarios();
  }, []);

  const handleToggleEstado = async (id: number) => {
    try {
      setTogglingId(id);
      await toggleEstadoUsuario(id);
      setUsuarios(prev => prev.map(u => u.id === id ? { ...u, activo: !u.activo } : u));
    } catch (err) {
      showAlert(mensajeDeError(err, 'Error al cambiar el estado del usuario'), { variant: 'error' });
    } finally {
      setTogglingId(null);
    }
  };

  const filteredUsuarios = usuarios.filter(u => {
    const matchesSearch = searchTerm === '' || 
        `${u.nombre} ${u.apellido}`.toLowerCase().includes(searchTerm.toLowerCase()) ||
        u.email.toLowerCase().includes(searchTerm.toLowerCase());
    
    const matchesRole = roleFilter === '' || u.rol === roleFilter;

    return matchesSearch && matchesRole;
  });

  const { ordenadas, orden } = useSort(filteredUsuarios, { nombre: u => `${u.nombre} ${u.apellido}` });

  return (
    <div className="vigia-page-container">
      <Container>
        <div className="vigia-page-header">
          <h2 className="vigia-page-title">Usuarios</h2>
        </div>

        <div className="d-flex flex-column flex-md-row justify-content-between mb-4 gap-3">
          <Form.Control
            type="text"
            placeholder="Buscar por nombre o email..."
            value={searchTerm}
            onChange={(e) => setSearchTerm(e.target.value)}
            style={{ maxWidth: '400px' }}
          />
          <Form.Select 
            value={roleFilter} 
            onChange={(e) => setRoleFilter(e.target.value)}
            style={{ maxWidth: '250px' }}
          >
            <option value="">Todos los roles</option>
            <option value="ADMINISTRADOR">Administrador</option>
            <option value="PRODUCTOR">Productor</option>
            <option value="VETERINARIO">Veterinario</option>
            <option value="CAMPERO">Campero</option>
          </Form.Select>
        </div>

        {error && <Alert variant="danger">{error}</Alert>}

        {loading ? (
          <PageSpinner />
        ) : (
          <div className="vigia-table-wrapper">
            <table className="vigia-table">
              <thead>
                <tr>
                  <SortableTh campo="nombre" orden={orden}>Nombre Completo</SortableTh>
                  <SortableTh campo="email" orden={orden}>Email</SortableTh>
                  <SortableTh campo="rol" orden={orden}>Rol</SortableTh>
                  <SortableTh campo="activo" orden={orden}>Estado</SortableTh>
                  <th>Acciones</th>
                </tr>
              </thead>
              <tbody>
                {ordenadas.length === 0 ? (
                  <TableMessage colSpan={5}>No se encontraron usuarios que coincidan con la búsqueda.</TableMessage>
                ) : (
                  ordenadas.map((u) => (
                    <tr key={u.id}>
                      <td className="fw-medium text-dark">{u.nombre} {u.apellido}</td>
                      <td>
                        <a href={`mailto:${u.email}`} className="text-decoration-none text-muted">
                          {u.email}
                        </a>
                      </td>
                      <td>{u.rol}</td>
                      <td>
                        <EstadoBadge tono={u.activo ? 'navy' : 'gris'}>{u.activo ? 'ACTIVO' : 'INACTIVO'}</EstadoBadge>
                      </td>
                      <td>
                        <Button
                          variant={u.activo ? 'outline-danger' : 'outline-success'}
                          size="sm"
                          className="border-0 fw-semibold"
                          onClick={() => handleToggleEstado(u.id)}
                          disabled={togglingId === u.id}
                        >
                          {togglingId === u.id ? (
                            <Spinner as="span" animation="border" size="sm" role="status" aria-hidden="true" />
                          ) : (
                            u.activo ? 'Desactivar' : 'Activar'
                          )}
                        </Button>
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        )}
      </Container>
    </div>
  );
}
