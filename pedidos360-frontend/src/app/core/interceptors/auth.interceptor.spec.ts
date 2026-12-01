import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { API_CONFIG } from '../config/api.config';
import { AuthService } from '../services/auth.service';
import { authInterceptor } from './auth.interceptor';

describe('authInterceptor', () => {
  let http: HttpClient;
  let backend: HttpTestingController;

  beforeEach(() => {
    document.cookie = 'XSRF-TOKEN=valor-csrf';
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { token: () => 'token-local' } },
      ],
    });
    http = TestBed.inject(HttpClient);
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  it('no envía cookies ni cabecera anti-CSRF al BFF', () => {
    http.post(`${API_CONFIG.bff}/auth/entra-sync`, {}).subscribe();
    const req = backend.expectOne(`${API_CONFIG.bff}/auth/entra-sync`).request;
    expect(req.withCredentials).toBe(false);
    expect(req.headers.has('X-XSRF-TOKEN')).toBe(false);
    expect(req.headers.has('Authorization')).toBe(false);
  });

  it('mantiene sesión local, cookies y anti-CSRF en los microservicios', () => {
    http.post(`${API_CONFIG.pedidos}/pedidos`, {}).subscribe();
    const req = backend.expectOne(`${API_CONFIG.pedidos}/pedidos`).request;
    expect(req.withCredentials).toBe(true);
    expect(req.headers.get('Authorization')).toBe('Bearer token-local');
    expect(req.headers.get('X-XSRF-TOKEN')).toBe('valor-csrf');
  });
});
