import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from 'react'
import { api, setUnauthorizedHandler, tokenStore } from './api'
import type { Me, TokenResponse } from './types'

interface AuthState {
  user: Me | null
  loading: boolean
  login: (email: string, password: string) => Promise<Me>
  register: (fullName: string, email: string, password: string) => Promise<Me>
  acceptToken: (t: TokenResponse) => Me
  logout: () => void
  refresh: () => Promise<void>
}

const AuthContext = createContext<AuthState | null>(null)

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<Me | null>(null)
  const [loading, setLoading] = useState(true)

  const logout = useCallback(() => { tokenStore.clear(); setUser(null) }, [])

  const refresh = useCallback(async () => {
    if (!tokenStore.get()) { setUser(null); return }
    try { setUser(await api.get<Me>('/api/v1/me')) } catch { logout() }
  }, [logout])

  useEffect(() => {
    setUnauthorizedHandler(logout)
    refresh().finally(() => setLoading(false))
  }, [refresh, logout])

  const acceptToken = (t: TokenResponse) => { tokenStore.set(t.accessToken); setUser(t.user); return t.user }

  const login = async (email: string, password: string) =>
    acceptToken(await api.post<TokenResponse>('/api/v1/auth/login', { email, password }))

  const register = async (fullName: string, email: string, password: string) =>
    acceptToken(await api.post<TokenResponse>('/api/v1/auth/register', { fullName, email, password }))

  return <AuthContext.Provider value={{ user, loading, login, register, acceptToken, logout, refresh }}>{children}</AuthContext.Provider>
}

export function useAuth() {
  const ctx = useContext(AuthContext)
  if (!ctx) throw new Error('useAuth outside AuthProvider')
  return ctx
}
