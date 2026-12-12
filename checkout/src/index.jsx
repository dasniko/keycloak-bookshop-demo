import axios from "axios";
import Keycloak from "keycloak-js";
import { createRoot } from "react-dom/client";
import Checkout from "./Checkout";
import 'bootstrap/dist/css/bootstrap.css'

const kc = new Keycloak('/keycloak.json');


// HTTP

axios.defaults.baseURL = window.BOOKSHOP_CONFIG?.cartUrl || 'https://localhost:8083';
axios.interceptors.request.use((config) =>
	kc.updateToken(5)
		.then(() => {
			config.headers.Authorization = `Bearer ${kc.token}`;
			return Promise.resolve(config);
		})
		.catch(() => login())
);


// APP

// No onLoad 'login-required': since keycloak-js 26, acr_values can only be passed to login(), not to init().
// login() and onAuthLogout replace it: a session ended elsewhere leads to a new login, as with 'login-required'.
const login = () => kc.login({ acrValues: window.sessionStorage.getItem('ACR') || undefined });
kc.onAuthLogout = login;

kc.init({
	checkLoginIframe: window.BOOKSHOP_CONFIG?.checkLoginIframe ?? true,
	enableLogging: true,
	scope: window.sessionStorage.getItem('scope') || undefined,
})
	.then((authenticated) => {
		if (!authenticated) {
			return login();
		}
		createRoot(document.getElementById("app")).render(<Checkout kc={kc}/>)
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
