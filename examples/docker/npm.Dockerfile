FROM node:22

# package.json refers to the npm library by its path in the repository
COPY --from=wirespec /npm /wirespec/src/plugin/npm/build/dist/js/productionLibrary
WORKDIR /wirespec/examples/npm-typescript
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
RUN npm run build

CMD ["npm", "test"]
