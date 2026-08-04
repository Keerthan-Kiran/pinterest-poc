import { NavLink, Navigate, Route, Routes } from 'react-router-dom';
import ConnectPage from './pages/ConnectPage';
import CallbackPage from './pages/CallbackPage';
import ComposePage from './pages/ComposePage';
import PinsPage from './pages/PinsPage';

export default function App() {
  return (
    <div className="app">
      <header className="app-header">
        <div>
          <h1>Pinterest POC</h1>
          <p className="muted">BloomSocial — connect and post, Pinterest API v5</p>
        </div>
        <nav>
          <NavLink to="/connect">Connect</NavLink>
          <NavLink to="/pins">Pins</NavLink>
          <NavLink to="/compose">Compose</NavLink>
        </nav>
      </header>

      <main>
        <Routes>
          <Route path="/" element={<Navigate to="/connect" replace />} />
          <Route path="/connect" element={<ConnectPage />} />
          {/*
            Must stay in sync with the backend's callbackRedirect(), which sends the browser to
            {app.frontend-url}/pinterest/callback after the OAuth exchange.
          */}
          <Route path="/pinterest/callback" element={<CallbackPage />} />
          <Route path="/pins" element={<PinsPage />} />
          <Route path="/compose" element={<ComposePage />} />
          <Route path="*" element={<Navigate to="/connect" replace />} />
        </Routes>
      </main>
    </div>
  );
}
