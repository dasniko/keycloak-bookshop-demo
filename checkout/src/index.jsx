import Keycloak from "keycloak-js";
import { createRoot } from "react-dom/client";
import Checkout from "./Checkout";
import 'bootstrap/dist/css/bootstrap.css'

const kc = new Keycloak('/keycloak.json');


// HTTP

const cartUrl = window.BOOKSHOP_CONFIG?.cartUrl || 'https://localhost:8083';

// kc.fetch() replaces the Bearer header with a DPoP-bound token and a DPoP proof for this request (dpopConfig in init()).
const cartFetch = async (path, init = {}) => {
	try {
		await kc.updateToken(5);
	} catch {
		await login();
		throw new Error('Session expired, redirecting to login');
	}
	const response = await kc.fetch(cartUrl + path, { ...init, headers: { ...init.headers, Authorization: `Bearer ${kc.token}` } });
	if (!response.ok) {
		throw new Error(`${init.method || 'GET'} ${path}: HTTP ${response.status}`);
	}
	return response;
};


// APP

// No onLoad 'login-required': since keycloak-js 26, acr_values can only be passed to login(), not to init().
// login() and onAuthLogout replace it: a session ended elsewhere leads to a new login, as with 'login-required'.
const login = () => kc.login({ acrValues: window.sessionStorage.getItem('ACR') || undefined });
kc.onAuthLogout = login;

kc.init({
	checkLoginIframe: window.BOOKSHOP_CONFIG?.checkLoginIframe ?? true,
	enableLogging: true,
	dpopConfig: { mode: 'strict' },
	scope: window.sessionStorage.getItem('scope') || undefined,
})
	.then((authenticated) => {
		if (!authenticated) {
			return login();
		}
		createRoot(document.getElementById("app")).render(<Checkout kc={kc} cartFetch={cartFetch}/>)
	})
	.catch(console.error);


window.setAcrValues = (acrValues) => {
	if (acrValues) {
		window.sessionStorage.setItem('ACR', acrValues);
	} else {
		window.sessionStorage.removeItem("ACR");
	}
}

window.setScope = (scope) => {
	if (scope) {
		window.sessionStorage.setItem("scope", scope);
	} else {
		window.sessionStorage.removeItem("scope")
	}
}
