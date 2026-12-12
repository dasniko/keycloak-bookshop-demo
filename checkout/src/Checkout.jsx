import { useEffect, useState } from "react";

const Checkout = ({ kc, cartFetch }) => {

	const [books, setBooks] = useState([]);

	useEffect(() => {
		cartFetch('/cart')
			.then((response) => response.json())
			.then(setBooks)
			.catch(console.error);
	}, []);

	const doCheckout = () => {
		window.alert('Thank you for your order!');
		console.log(`User ${kc.idTokenParsed?.preferred_username} just bought these books: ${books.map((b) => b.title).join(', ')}`);
		cartFetch('/cart', { method: 'DELETE' }).then(() => setBooks([])).catch(console.error);
	};

	const getShopLink = () => {
		const shopUrl = window.BOOKSHOP_CONFIG?.shopUrl || `//${window.location.hostname}:8081`;
		return `${shopUrl}/shop`;
	};

	return (
		<>
			<header className="d-flex flex-wrap justify-content-center py-3 mb-4 border-bottom">
				<a href="/" className="d-flex align-items-center mb-3 mb-md-0 me-md-auto link-body-emphasis text-decoration-none">
					<img src="/smile.jpg" className="me-3" style={{ width: 100 }} alt=""/>
					<span className="fs-3 fw-semibold text-body-emphasis">Smiling Bookshop Checkout</span>
				</a>
				<ul className="nav nav-pills">
					<li className="nav-item"><a href={getShopLink()} className="nav-link">Back to shop</a></li>
					<li className="nav-item nav-link mx-3 text-body">{kc.idTokenParsed?.name}</li>
					<li className="nav item d-flex align-items-center">
						{kc.idTokenParsed?.picture ? (
							<img src={kc.idTokenParsed?.picture} alt={kc.idTokenParsed?.name} style={{ width: 32, height: 32 }} className="rounded-circle"/>
						) : (
						<svg xmlns="http://www.w3.org/2000/svg" width="32" height="32" fill="currentColor" className="bi bi-person-circle" viewBox="0 0 16 16">
							<path d="M11 6a3 3 0 1 1-6 0 3 3 0 0 1 6 0"/>
							<path fillRule="evenodd" d="M0 8a8 8 0 1 1 16 0A8 8 0 0 1 0 8m8-7a7 7 0 0 0-5.468 11.37C3.242 11.226 4.805 10 8 10s4.757 1.225 5.468 2.37A7 7 0 0 0 8 1"/>
						</svg>
					)}
					</li>
					<li className="nav-item"><a href="#" onClick={(e) => {
						// keycloak-js uses location.href as post_logout_redirect_uri, and since the DPoP update it reads it only after an await.
						// Without preventDefault, href="#" has changed it to ".../#" by then, which Keycloak rejects as an invalid redirect URI.
						e.preventDefault();
						kc.logout();
					}} className="nav-link">Logout</a></li>
				</ul>
			</header>
			<main className="mx-auto my-5" style={{ width: 600 }}>
				<h2 className="my-5"><i>Ready to checkout your order!?</i></h2>
				{books.length ? (
					<form>
						<table className="table">
							<thead>
							<tr>
								<th>ID</th>
								<th>Title</th>
								<th>Author</th>
							</tr>
							</thead>
							<tbody>
							{books.map((book) => (
								<tr key={book.id}>
									<td>{book.id}</td>
									<td>{book.title}</td>
									<td>{book.author}</td>
								</tr>
							))}
							</tbody>
						</table>
						<div style={{ textAlign: 'right' }}>
							<button type="button" className="btn btn-danger" onClick={doCheckout}>Checkout</button>
						</div>
					</form>
				) : (
					<div className="badge text-bg-warning fs-5">No items in cart!</div>
				)}
			</main>
			<footer>
				<hr/>
				<p className="text-muted">
					<small>&copy; Niko Köbler | <a href="http://keycloak-experte.de" target="_blank">keycloak-experte.de</a></small>
				</p>
			</footer>
		</>
	);
}

export default Checkout
