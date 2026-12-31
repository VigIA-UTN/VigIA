import { Spinner } from 'react-bootstrap';

/** Carga de una página o sección. Dentro de un botón va el <Spinner size="sm" /> de react-bootstrap. */
export default function PageSpinner({ size, className = 'mt-5' }: { size?: 'sm'; className?: string }) {
  return (
    <div className={`text-center ${className}`}>
      <Spinner animation="border" size={size} style={{ color: '#1E3A5F' }} />
    </div>
  );
}
