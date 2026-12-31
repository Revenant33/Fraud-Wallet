
import Keycloak from 'keycloak-js'

const keycloak = new Keycloak({
  url: 'http://localhost:8180',
  realm: 'fraud-wallet',
  clientId: 'fraud-wallet-web',
})

export const initKeycloak = () =>
  keycloak.init({
    onLoad: 'check-sso',
    pkceMethod: 'S256',
    checkLoginIframe: false,
  })

export const login = () => keycloak.login()

export const logout = () =>
  keycloak.logout({
    redirectUri: window.location.origin,
  })

export const getToken = () => keycloak.token

export default keycloak
